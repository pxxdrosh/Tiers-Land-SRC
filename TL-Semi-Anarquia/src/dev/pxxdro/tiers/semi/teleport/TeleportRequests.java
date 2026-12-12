package dev.pxxdro.tiers.semi.teleport;

import dev.pxxdro.tiers.semi.rp.PackText;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class TeleportRequests implements Listener {
    static final Set<String> COMMANDS = Set.of("tpa", "tpaccept", "tpdeny", "tpyes", "tpno");
    private final PackText text;
    private final WarmupTeleports teleports;
    private final int expirySeconds;
    private final int warmupSeconds;
    private final Map<UUID, Offer> outgoing = new HashMap<>();

    public TeleportRequests(JavaPlugin plugin, PackText text, WarmupTeleports teleports) {
        this.text = text;
        this.teleports = teleports;
        expirySeconds = Math.clamp(plugin.getConfig().getInt("teleport.tpa.expiry-seconds", 60), 10, 180);
        warmupSeconds = Math.clamp(plugin.getConfig().getInt("teleport.tpa.warmup-seconds", 3), 1, 120);
        plugin.registerCommand("tpa", "Pede teleporte até outro jogador.", new BasicCommand() {
            @Override
            public void execute(CommandSourceStack source, String[] args) {
                if (source.getSender() instanceof Player player) sendOffer(player, args);
                else source.getSender().sendMessage(text.legacy("&cApenas jogadores podem usar /tpa."));
            }

            @Override
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                if (!(source.getSender() instanceof Player player) || args.length > 1) return List.of();
                String input = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
                return Bukkit.getOnlinePlayers().stream().filter(target -> !target.equals(player) && player.canSee(target))
                        .map(Player::getName).filter(name -> name.toLowerCase(Locale.ROOT).startsWith(input)).sorted().toList();
            }
        });
        plugin.registerCommand("tpaccept", "Aceita um pedido de teleporte.", List.of("tpyes"), (source, args) -> respond(source, args, true));
        plugin.registerCommand("tpdeny", "Recusa um pedido de teleporte.", List.of("tpno"), (source, args) -> respond(source, args, false));
    }

    public void prune() {
        long now = System.nanoTime();
        outgoing.values().removeIf(offer -> offer.expiry() - now <= 0);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        outgoing.remove(id);
        outgoing.values().removeIf(offer -> offer.target().equals(id));
    }

    private void sendOffer(Player sender, String[] args) {
        if (args.length != 1) {
            send(sender, "&cUse /tpa <jogador>.");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || !sender.canSee(target)) {
            send(sender, "&cJogador indisponível.");
            return;
        }
        if (target.equals(sender)) {
            send(sender, "&cEscolha outro jogador.");
            return;
        }
        if (!available(sender, target)) {
            send(sender, "&cOs dois jogadores precisam estar fora de combate e do bloqueio por dano.");
            return;
        }
        prune();
        if (outgoing.containsKey(sender.getUniqueId())) {
            send(sender, "&eVocê já tem um pedido pendente. Aguarde a resposta ou a expiração.");
            return;
        }
        long expires = System.nanoTime() + TimeUnit.SECONDS.toNanos(expirySeconds);
        outgoing.put(sender.getUniqueId(), new Offer(sender.getUniqueId(), sender.getName(), target.getUniqueId(), expires));
        send(sender, "&aPedido enviado para &f" + target.getName() + "&a. Expira em &f" + expirySeconds + "s&a.");
        target.sendMessage(text.legacy("&f" + sender.getName() + " &7quer se teleportar até você. ")
                .append(text.legacy("&a[Aceitar]").clickEvent(ClickEvent.runCommand("/tpaccept " + sender.getName())))
                .append(text.legacy(" &c[Recusar]").clickEvent(ClickEvent.runCommand("/tpdeny " + sender.getName()))));
    }

    private void respond(CommandSourceStack source, String[] args, boolean accept) {
        if (!(source.getSender() instanceof Player target)) {
            source.getSender().sendMessage(text.legacy("&cApenas jogadores podem responder a um /tpa."));
            return;
        }
        String command = accept ? "/tpaccept" : "/tpdeny";
        if (args.length > 1) {
            send(target, "&cUse " + command + " [jogador].");
            return;
        }
        prune();
        List<Offer> candidates = outgoing.values().stream().filter(offer -> offer.target().equals(target.getUniqueId()))
                .filter(offer -> args.length == 0 || offer.senderName().equalsIgnoreCase(args[0])).toList();
        if (candidates.isEmpty()) {
            send(target, "&cVocê não tem um pedido de teleporte ativo" + (args.length == 1 ? " desse jogador." : "."));
            return;
        }
        if (candidates.size() > 1) {
            send(target, "&eVocê recebeu vários pedidos. Use &f" + command + " <jogador>&e.");
            return;
        }
        Offer offer = candidates.getFirst();
        Player sender = Bukkit.getPlayer(offer.sender());
        if (sender == null || !sender.canSee(target)) {
            outgoing.remove(offer.sender());
            send(target, "&cO pedido não está mais disponível.");
            return;
        }
        if (!accept) {
            outgoing.remove(offer.sender());
            send(target, "&7Pedido recusado.");
            send(sender, "&c" + target.getName() + " recusou seu pedido.");
            return;
        }
        if (!available(sender, target)) {
            send(target, "&cOs dois jogadores precisam estar fora de combate e do bloqueio por dano.");
            return;
        }
        if (teleports.requestAfter(sender, target.getName(), warmupSeconds, () -> sender.canSee(target) && available(sender, target),
                (active, destination) -> destination.accept(target.getLocation()))) {
            outgoing.remove(offer.sender());
            send(target, "&aPedido aceito. &f" + sender.getName() + " &apode chegar após a espera.");
        } else {
            send(target, "&eO jogador já tem outro teleporte em andamento. Tente aceitar novamente.");
        }
    }

    private boolean available(Player first, Player second) {
        return first.isOnline() && second.isOnline() && !first.isDead() && !second.isDead()
                && !teleports.locked(first) && !teleports.locked(second);
    }

    private void send(Player player, String message) {
        player.sendMessage(text.legacy(message));
    }

    private record Offer(UUID sender, String senderName, UUID target, long expiry) {}
}
