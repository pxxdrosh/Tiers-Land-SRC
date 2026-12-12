package dev.pxxdro.tiers.semi.pvp;

import dev.pxxdro.tiers.semi.events.Airdrops;
import dev.pxxdro.tiers.semi.events.EventTime;
import dev.pxxdro.tiers.semi.events.Koth;
import dev.pxxdro.tiers.semi.rp.PackText;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

public final class SemiCommands {
    private final PackText text;
    private final PvpLedger ledger;
    private final Combat combat;
    private final Airdrops airdrop;
    private final Koth koth;

    public SemiCommands(PackText text, PvpLedger ledger, Combat combat, Airdrops airdrop, Koth koth) {
        this.text = text;
        this.ledger = ledger;
        this.combat = combat;
        this.airdrop = airdrop;
        this.koth = koth;
    }

    public void register(JavaPlugin plugin) {
        plugin.registerCommand("pvp", "Exibe os dados PvP de um jogador.", (source, args) -> profile(source.getSender(), args));
        plugin.registerCommand("rankingpvp", "Exibe o top 10 do PvP.", List.of("elo", "pvp-top"),
                (source, args) -> ranking(source.getSender()));
        plugin.registerCommand("bounty", "Lista ou coloca recompensas.", List.of("recompensa"),
                (source, args) -> bounty(source.getSender(), args));
        plugin.registerCommand("procurados", "Mostra os jogadores com recompensa automática.", List.of("wanted"),
                (source, args) -> wanted(source.getSender()));
        plugin.registerCommand("reputacao", "Mostra a fama PvP.", List.of("fama"), (source, args) -> {
            PvpLedger.Profile profile = args.length == 1 ? ledger.find(args[0])
                    : args.length == 0 && source.getSender() instanceof Player player ? ledger.profile(player.getUniqueId()) : null;
            if (profile == null) send(source.getSender(), "&cUse /reputacao [jogador conhecido].");
            else showReputation(source.getSender(), profile);
        });
        plugin.registerCommand("eventos", "Mostra o status dos eventos.", List.of("events"),
                (source, args) -> events(source.getSender()));
        plugin.registerCommand("saldopvp", "Mostra seu saldo de créditos.", List.of("saldo"),
                (source, args) -> balance(source.getSender()));
        plugin.registerCommand("pagarpvp", "Transfere créditos para outro jogador.", List.of("paypvp"),
                (source, args) -> pay(source.getSender(), args));
        plugin.registerCommand("combate", "Mostra o tempo restante da marca de combate.", List.of("combat"),
                (source, args) -> combat(source.getSender()));
        plugin.registerCommand("sma", "Administra eventos e créditos do Semi-Anarquia.", new BasicCommand() {
            @Override
            public void execute(CommandSourceStack source, String[] args) {
                admin(source.getSender(), args);
            }

            @Override
            public String permission() {
                return "tlsemi.events.admin";
            }

            @Override
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                if (args.length <= 1) return matching(List.of("koth", "airdrop", "credits"), args.length == 0 ? "" : args[0]);
                if (args.length == 2) {
                    List<String> actions = switch (args[0].toLowerCase(Locale.ROOT)) {
                        case "credits" -> List.of("give");
                        case "koth" -> List.of("start", "stop", "set");
                        case "airdrop" -> List.of("start", "stop");
                        default -> List.of();
                    };
                    return matching(actions, args[1]);
                }
                if (args.length == 3 && args[0].equalsIgnoreCase("credits")) {
                    return matching(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[2]);
                }
                return List.of();
            }
        });
    }

    private void profile(CommandSender sender, String[] args) {
        if (args.length > 1 || (args.length == 0 && !(sender instanceof Player))) {
            send(sender, "&cUse /pvp [jogador].");
            return;
        }
        PvpLedger.Profile profile = args.length == 0 ? ledger.profile(((Player) sender).getUniqueId()) : ledger.find(args[0]);
        if (profile == null) {
            send(sender, "&cJogador desconhecido neste servidor.");
            return;
        }
        String ratio = String.format(Locale.forLanguageTag("pt-BR"), "%.2f", profile.kills() / (double) Math.max(1, profile.deaths()));
        send(sender, "&d&lPvP &8· &f" + profile.name());
        send(sender, "&7Elo: &d" + profile.elo() + " &8· &7Kills válidas: &c" + profile.kills()
                + " &8· &7Mortes: &c" + profile.deaths() + " &8· &7K/D: &f" + ratio);
        send(sender, "&7Sequência: &d" + profile.streak() + " &8· &7Recorde: &d" + profile.best()
                + " &8· &7Bounty: &6" + profile.bounty() + " créditos");
        showReputation(sender, profile);
    }

    private void wanted(CommandSender sender) {
        if (sender instanceof Player player) {
            int remaining = ledger.killsUntilWanted(player.getUniqueId());
            if (remaining > 0) send(sender, "&7Para entrar nos Procurados &8· &f" + remaining + " &7abate(s) válido(s) restante(s).");
        }
        var wanted = ledger.wanted(10);
        if (wanted.isEmpty()) {
            send(sender, "&7Nenhum jogador procurado no momento.");
            return;
        }
        send(sender, "&c&lProcurados");
        wanted.forEach(profile -> send(sender, "&f" + profile.name() + " &8· &6" + profile.wanted()
                + " créditos &7de recompensa automática &8· &c" + profile.fame()));
    }

    private void showReputation(CommandSender sender, PvpLedger.Profile profile) {
        send(sender, "&7Fama de &f" + profile.name() + "&7: &d" + profile.fame() + " &8· &f" + profile.reputation()
                + " &7de reputação &8· &f" + profile.trades() + " &7trocas avaliadas");
    }

    private void ranking(CommandSender sender) {
        List<PvpLedger.Profile> top = ledger.ranking(10);
        if (top.isEmpty()) {
            send(sender, "&7O ranking ainda está vazio.");
            return;
        }
        send(sender, "&d&lRanking PvP");
        for (int index = 0; index < top.size(); index++) {
            PvpLedger.Profile profile = top.get(index);
            send(sender, "&8#" + (index + 1) + " &f" + profile.name() + " &8· &d" + profile.elo() + " Elo &8· &c" + profile.kills() + " kills");
        }
    }

    private void bounty(CommandSender sender, String[] args) {
        if (args.length == 0) {
            List<PvpLedger.Profile> targets = ledger.bounties(10);
            send(sender, targets.isEmpty() ? "&7Nenhuma recompensa ativa. &f/bounty <jogador> <créditos>" : "&6&lRecompensas ativas");
            targets.forEach(target -> send(sender, "&f" + target.name() + " &8· &6" + target.bounty() + " créditos"));
            return;
        }
        if (args.length == 1) {
            PvpLedger.Profile target = ledger.find(args[0]);
            if (target == null) send(sender, "&cJogador desconhecido neste servidor.");
            else send(sender, "&7Recompensa de &f" + target.name() + "&7: &6" + target.bounty() + " créditos");
            return;
        }
        if (args.length != 2 || !(sender instanceof Player player)) {
            send(sender, "&cUse /bounty <jogador> <créditos> no jogo.");
            return;
        }
        PvpLedger.Profile target = ledger.find(args[0]);
        long amount = amount(args[1]);
        if (target == null || amount == 0) {
            send(sender, "&cInforme um jogador conhecido e um valor inteiro positivo.");
            return;
        }
        String error = ledger.placeBounty(player.getUniqueId(), target.id(), amount);
        if (error != null) {
            send(sender, "&c" + error);
            return;
        }
        ledger.save();
        Bukkit.broadcast(text.legacy("&8[&6Bounty&8] &f" + target.name() + " &7agora vale &6"
                + (target.bounty() + amount) + " créditos&7."));
    }

    private void pay(CommandSender sender, String[] args) {
        if (args.length != 2 || !(sender instanceof Player player)) {
            send(sender, "&cUse /pagarpvp <jogador> <créditos> no jogo.");
            return;
        }
        PvpLedger.Profile target = ledger.find(args[0]);
        long amount = amount(args[1]);
        if (target == null || amount == 0) {
            send(sender, "&cInforme um jogador conhecido e um valor inteiro positivo.");
            return;
        }
        String error = ledger.transfer(player.getUniqueId(), target.id(), amount);
        if (error != null) {
            send(sender, "&c" + error);
            return;
        }
        ledger.save();
        send(sender, "&aVocê enviou &6" + amount + " créditos &apara &f" + target.name() + "&a.");
        Player recipient = Bukkit.getPlayer(target.id());
        if (recipient != null) send(recipient, "&aVocê recebeu &6" + amount + " créditos &ade &f" + player.getName() + "&a.");
    }

    private void events(CommandSender sender) {
        long now = EventTime.now();
        send(sender, "&d&lKOTH &8· " + koth.status(now));
        send(sender, "&d&lAirdrop &8· " + airdrop.status(now));
    }

    private void balance(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            send(sender, "&cApenas jogadores podem consultar o próprio saldo.");
            return;
        }
        send(sender, "&7Saldo PvP: &6" + ledger.profile(player.getUniqueId()).credits() + " créditos");
    }

    private void combat(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            send(sender, "&cApenas jogadores podem consultar a própria marca de combate.");
            return;
        }
        long left = combat.secondsLeft(player);
        send(sender, left > 0 ? "&cEm combate por mais &f" + left + "s&c." : "&aVocê está fora de combate.");
    }

    private void admin(CommandSender sender, String[] args) {
        if (!sender.hasPermission("tlsemi.events.admin")) {
            send(sender, "&cVocê não pode administrar os eventos.");
            return;
        }
        if (args.length == 2) {
            String event = args[0].toLowerCase(Locale.ROOT);
            String action = args[1].toLowerCase(Locale.ROOT);
            if (event.equals("koth") && action.equals("set")) {
                if (sender instanceof Player player) koth.setCenter(player, message -> send(sender, message));
                else send(sender, "&cEntre no jogo e fique no centro da arena para usar /sma koth set.");
                return;
            }
            if (event.equals("koth") || event.equals("airdrop")) {
                if (action.equals("start")) {
                    if (event.equals("koth")) koth.start(message -> send(sender, message));
                    else airdrop.start(message -> send(sender, message));
                    return;
                }
                if (action.equals("stop")) {
                    boolean stopped = event.equals("koth") ? koth.stop("&7Evento interrompido pela equipe.")
                            : airdrop.stop("&7Evento interrompido pela equipe.");
                    if (!stopped) send(sender, "&cEsse evento não está ativo.");
                    return;
                }
            }
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("credits") && args[1].equalsIgnoreCase("give")) {
            PvpLedger.Profile target = ledger.find(args[2]);
            long amount = amount(args[3]);
            if (target == null || amount == 0) {
                send(sender, "&cInforme um jogador conhecido e um valor inteiro positivo.");
                return;
            }
            var paid = ledger.award(target.id(), amount);
            if (paid.isEmpty()) send(sender, "&cNão foi possível registrar os créditos. O saldo foi preservado.");
            else send(sender, "&aCréditos concedidos para &f" + target.name() + "&a: &6" + paid.getAsLong());
            return;
        }
        send(sender, "&cUse /sma koth <start|stop|set>, /sma airdrop <start|stop> ou /sma credits give <jogador> <créditos>.");
    }

    private void send(CommandSender sender, String message) {
        sender.sendMessage(text.legacy(message));
    }

    private static long amount(String input) {
        try {
            long value = Long.parseLong(input);
            return value > 0 && value <= PvpLedger.MAX_CREDITS ? value : 0;
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static List<String> matching(List<String> options, String input) {
        String lower = input.toLowerCase(Locale.ROOT);
        return options.stream().filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }
}
