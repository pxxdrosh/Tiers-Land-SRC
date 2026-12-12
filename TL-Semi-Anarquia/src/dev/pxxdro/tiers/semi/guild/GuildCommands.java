package dev.pxxdro.tiers.semi.guild;

import dev.pxxdro.tiers.semi.pvp.PvpLedger;
import dev.pxxdro.tiers.semi.rp.PackText;
import dev.pxxdro.tiers.semi.teleport.BaseLocation;
import dev.pxxdro.tiers.semi.teleport.WarmupTeleports;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class GuildCommands implements BasicCommand {
    private final Guilds guilds;
    private final PackText text;
    private final PvpLedger ledger;
    private final WarmupTeleports teleports;

    public GuildCommands(Guilds guilds, PackText text, PvpLedger ledger, WarmupTeleports teleports) {
        this.guilds = guilds;
        this.text = text;
        this.ledger = ledger;
        this.teleports = teleports;
    }

    public void register(JavaPlugin plugin) {
        plugin.registerCommand("guilda", "Gerencia sua guilda, base e alianças.", List.of("clan"), this);
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        if (!(source.getSender() instanceof Player player)) {
            source.getSender().sendMessage(text.legacy("&cApenas jogadores podem usar /guilda."));
            return;
        }
        UUID id = player.getUniqueId();
        long now = Instant.now().getEpochSecond();
        if (args.length == 0 || args[0].equalsIgnoreCase("ajuda")) {
            help(player);
            return;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        String target = args.length > 1 ? args[1] : "";
        switch (action) {
            case "criar" -> {
                if (args.length < 3) send(player, "&cUse /guilda criar <TAG> <nome>.");
                else result(player, guilds.create(id, target, rest(args, 2)), "&aGuilda criada.");
            }
            case "info" -> show(player, target.isEmpty() ? guilds.get(id) : guilds.find(target));
            case "convidar" -> invite(player, target, now);
            case "aceitar" -> result(player, guilds.accept(id, target, now), "&aVocê entrou na guilda.");
            case "sair" -> result(player, guilds.leave(id), "&aVocê saiu da guilda.");
            case "expulsar", "lider" -> updateMember(player, action, target);
            case "dissolver" -> {
                if (!target.equalsIgnoreCase("confirmar")) send(player, "&cConfirme com /guilda dissolver confirmar.");
                else result(player, guilds.disband(id), "&aGuilda dissolvida.");
            }
            case "setbase" -> setBase(player);
            case "base" -> warp(player);
            case "aliar", "aceitaralianca", "desfazeralianca" -> diplomacy(player, action, target, now);
            case "chat" -> chat(player, rest(args, 1));
            default -> help(player);
        }
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        if (args.length > 1) return List.of();
        String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        return List.of("criar", "info", "convidar", "aceitar", "sair", "expulsar", "lider", "dissolver", "setbase",
                "base", "aliar", "aceitaralianca", "desfazeralianca", "chat").stream().filter(value -> value.startsWith(prefix)).toList();
    }

    private void help(Player player) {
        show(player, guilds.get(player.getUniqueId()));
        send(player, "&d/guilda &fcriar, info, convidar, aceitar, sair, expulsar, lider, dissolver");
        send(player, "&d/guilda &fsetbase, base, chat, aliar, aceitaralianca, desfazeralianca");
    }

    private void show(Player player, Guilds.Guild guild) {
        if (guild == null) {
            send(player, "&7Guilda não encontrada. Use &f/guilda criar <TAG> <nome>&7.");
            return;
        }
        PvpLedger.Profile leader = ledger.profile(guild.owner());
        send(player, "&d[" + guild.tag() + "] &f" + guild.name() + " &8· &7Líder &f" + leader.name());
        List<String> names = guild.members().stream().map(id -> ledger.profile(id).name()).sorted().toList();
        send(player, "&7Membros (&f" + names.size() + "&7): &f" + String.join(", ", names));
        send(player, "&7Alianças: &f" + (guild.allies().isEmpty() ? "Nenhuma" : String.join(", ", guild.allies().stream().sorted().toList())));
    }

    private void invite(Player player, String name, long now) {
        Player target = Bukkit.getPlayerExact(name);
        if (target == null) {
            send(player, "&cEscolha um jogador online.");
            return;
        }
        String error = guilds.invite(player.getUniqueId(), target.getUniqueId(), now);
        result(player, error, "&aConvite enviado para &f" + target.getName() + "&a.");
        if (error == null) {
            String tag = guilds.get(player.getUniqueId()).tag();
            send(target, "&dVocê foi convidado para &f[" + tag + "]&d. Use &f/guilda aceitar " + tag + "&d.");
        }
    }

    private void updateMember(Player player, String action, String name) {
        PvpLedger.Profile target = ledger.find(name);
        if (target == null) {
            send(player, "&cInforme o nome de um membro da guilda.");
            return;
        }
        UUID id = player.getUniqueId();
        if (action.equals("lider")) {
            result(player, guilds.transfer(id, target.id()), "&aLiderança transferida para &f" + target.name() + "&a.");
        } else {
            result(player, guilds.kick(id, target.id()), "&aMembro removido.");
        }
    }

    private void setBase(Player player) {
        if (teleports.locked(player) || !WarmupTeleports.safeBase(player.getLocation())) {
            send(player, "&cDefina a base em um lugar seguro, fora de combate e do bloqueio por dano.");
            return;
        }
        result(player, guilds.setBase(player.getUniqueId(), BaseLocation.from(player.getLocation())), "&aBase da guilda definida.");
    }

    private void warp(Player player) {
        UUID id = player.getUniqueId();
        Guilds.Guild guild = guilds.get(id);
        if (guild == null || guild.base() == null) {
            send(player, "&cSua guilda ainda não tem uma base definida.");
            return;
        }
        BaseLocation base = guild.base();
        teleports.request(player, "a base da guilda", () -> guilds.get(id) == guild && base.equals(guild.base()),
                (active, target) -> target.accept(base.resolve()));
    }

    private void diplomacy(Player player, String action, String tag, long now) {
        UUID id = player.getUniqueId();
        Guilds.Guild other = guilds.find(tag);
        String error = switch (action) {
            case "aliar" -> guilds.alliance(id, tag, now);
            case "aceitaralianca" -> guilds.acceptAlliance(id, tag, now);
            default -> guilds.endAlliance(id, tag, now);
        };
        if (error != null) {
            send(player, "&c" + error);
            return;
        }
        String sender = guilds.get(id).tag();
        switch (action) {
            case "aliar" -> {
                send(player, "&aProposta enviada para &f[" + other.tag() + "]&a.");
                notifyLeader(other, "&d[" + sender + "] propôs uma aliança. Use &f/guilda aceitaralianca " + sender + "&d.");
            }
            case "aceitaralianca" -> {
                send(player, "&aAliança firmada com &f[" + other.tag() + "]&a.");
                notifyLeader(other, "&a[" + sender + "] aceitou sua proposta de aliança.");
            }
            default -> {
                send(player, "&eAliança desfeita com &f[" + other.tag() + "]&e.");
                notifyLeader(other, "&e[" + sender + "] desfez a aliança.");
            }
        }
    }

    private void chat(Player player, String message) {
        Guilds.Guild guild = guilds.get(player.getUniqueId());
        if (guild == null || message.isBlank()) {
            send(player, "&cEntre em uma guilda e use /guilda chat <mensagem>.");
            return;
        }
        Component line = text.legacy("&8[&dGuilda&8] &f" + player.getName() + guilds.suffix(player.getUniqueId()) + "&7: ")
                .append(Component.text(message));
        for (UUID member : guild.members()) {
            Player online = Bukkit.getPlayer(member);
            if (online != null) online.sendMessage(line);
        }
    }

    private void notifyLeader(Guilds.Guild guild, String message) {
        Player leader = Bukkit.getPlayer(guild.owner());
        if (leader != null) send(leader, message);
    }

    private void result(Player player, String error, String success) {
        send(player, error == null ? success : "&c" + error);
    }

    private void send(Player player, String message) {
        player.sendMessage(text.legacy(message));
    }

    private static String rest(String[] args, int start) {
        return String.join(" ", Arrays.copyOfRange(args, start, args.length)).strip();
    }
}
