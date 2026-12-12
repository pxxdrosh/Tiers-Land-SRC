package dev.pxxdro.tiers.semi.teleport;

import dev.pxxdro.tiers.semi.pvp.Combat;
import dev.pxxdro.tiers.semi.rp.PackText;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Level;

public final class WarmupTeleports implements Listener {
    private static final Set<String> INDIVIDUAL = Set.of("tp", "teleport", "tpa", "tpahere", "tpaccept", "tpdeny", "tpyes",
            "tpno", "call", "etp", "etpa", "etpahere", "etpaccept", "tphere", "etphere", "tpall", "etpall");
    private static final long SEARCH_TIMEOUT = TimeUnit.SECONDS.toNanos(30);
    private final JavaPlugin plugin;
    private final PackText text;
    private final Combat combat;
    private final int delay;
    private final long damageLockNanos;
    private final boolean individualDisabled;
    private final boolean tpaEnabled;
    private final String namespace;
    private final Map<UUID, Long> lastDamage = new HashMap<>();
    private final Map<UUID, Request> pending = new HashMap<>();
    private long nextDamagePrune;

    public WarmupTeleports(JavaPlugin plugin, PackText text, Combat combat) {
        this.plugin = plugin;
        this.text = text;
        this.combat = combat;
        delay = Math.clamp(plugin.getConfig().getInt("teleport.warmup-seconds", 15), 1, 120);
        damageLockNanos = TimeUnit.SECONDS.toNanos(Math.clamp(plugin.getConfig().getInt("teleport.damage-lock-seconds", 15), 1, 120));
        individualDisabled = plugin.getConfig().getBoolean("teleport.disable-individual", true);
        tpaEnabled = plugin.getConfig().getBoolean("teleport.tpa.enabled", true);
        namespace = plugin.getName().toLowerCase(Locale.ROOT);
    }

    public boolean request(Player player, String label, Destination destination) {
        return request(player, label, () -> true, destination);
    }

    public boolean request(Player player, String label, BooleanSupplier valid, Destination destination) {
        return request(player, label, valid, destination, () -> {});
    }

    public boolean request(Player player, String label, BooleanSupplier valid, Destination destination, Runnable arrived) {
        return requestAfter(player, label, delay, valid, destination, arrived);
    }

    public boolean requestAfter(Player player, String label, int seconds, BooleanSupplier valid, Destination destination) {
        return requestAfter(player, label, seconds, valid, destination, () -> {});
    }

    private boolean requestAfter(Player player, String label, int seconds, BooleanSupplier valid, Destination destination, Runnable arrived) {
        if (locked(player)) {
            send(player, "&cEspere o combate ou o bloqueio por dano terminar para se teleportar.");
            return false;
        }
        if (pending.containsKey(player.getUniqueId())) {
            send(player, "&eVocê já tem um teleporte em andamento.");
            return false;
        }
        long ready = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        pending.put(player.getUniqueId(), new Request(player, player.getLocation(), label, ready, valid, destination, arrived));
        send(player, "&dTeleporte para " + label + " em &f" + seconds + "s&d. Fique parado.");
        return true;
    }

    public boolean locked(Player player) {
        Long hit = lastDamage.get(player.getUniqueId());
        return combat.isTagged(player) || (hit != null && System.nanoTime() - hit < damageLockNanos);
    }

    public void tick() {
        long now = System.nanoTime();
        if (nextDamagePrune == 0 || now - nextDamagePrune >= 0) {
            lastDamage.values().removeIf(hit -> now - hit >= damageLockNanos);
            nextDamagePrune = now + TimeUnit.SECONDS.toNanos(1);
        }
        if (pending.isEmpty()) return;
        for (Request request : new ArrayList<>(pending.values())) {
            Player player = request.player;
            if (!current(request)) {
                pending.remove(player.getUniqueId(), request);
                continue;
            }
            if (locked(player)) {
                cancel(player, "&cTeleporte cancelado por combate ou dano.");
                continue;
            }
            if (!request.valid.getAsBoolean()) {
                cancel(player, "&cTeleporte cancelado porque o destino mudou ou ficou indisponível.");
                continue;
            }
            if (request.searchDeadline != 0) {
                if (now - request.searchDeadline >= 0) {
                    cancel(player, "&cO terreno demorou demais para carregar. Tente o teleporte novamente.");
                }
                continue;
            }
            long left = request.ready - now;
            if (left > 0) {
                long seconds = TimeUnit.NANOSECONDS.toSeconds(left + 999_999_999);
                if (request.shownSeconds != seconds) {
                    request.shownSeconds = seconds;
                    player.sendActionBar(text.legacy("&dTeleporte em &f" + seconds + "s"));
                }
                continue;
            }
            request.searchDeadline = now + SEARCH_TIMEOUT;
            player.sendActionBar(text.legacy("&dProcurando um destino seguro..."));
            try {
                request.destination.resolve(() -> current(request), target -> arrive(request, target));
            } catch (RuntimeException error) {
                cancel(player, "&cFalha ao procurar um destino seguro.");
                plugin.getLogger().log(Level.WARNING, "Falha ao resolver um destino de teleporte.", error);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || event.getFinalDamage() <= 0) return;
        lastDamage.put(player.getUniqueId(), System.nanoTime());
        cancel(player, "&cTeleporte cancelado porque você tomou dano.");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Request request = pending.get(event.getPlayer().getUniqueId());
        if (request == null) return;
        Location at = event.getTo();
        if (!request.origin.getWorld().equals(at.getWorld()) || request.origin.distanceSquared(at) > 0.04) {
            cancel(event.getPlayer(), "&cTeleporte cancelado porque você se moveu.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void blockIndividual(PlayerCommandPreprocessEvent event) {
        if (!individualDisabled || event.getPlayer().hasPermission("tlsemi.teleport.admin")) return;
        String command = event.getMessage().split("\\s+", 2)[0].substring(1).toLowerCase(Locale.ROOT);
        if (!blocksIndividual(command, namespace, tpaEnabled)) return;
        event.setCancelled(true);
        send(event.getPlayer(), tpaEnabled ? "&cUse /tpa para pedir teleporte a outro jogador."
                : "&cTeleporte entre jogadores desativado. Use /home ou /guilda base.");
    }

    static boolean blocksIndividual(String command, String pluginNamespace, boolean tpaEnabled) {
        int separator = command.lastIndexOf(':');
        String root = command.substring(separator + 1);
        if (!INDIVIDUAL.contains(root)) return false;
        boolean ownCommand = separator < 0 || command.substring(0, separator).equals(pluginNamespace);
        return !tpaEnabled || !ownCommand || !TeleportRequests.COMMANDS.contains(root);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void blockAfterDamage(PlayerTeleportEvent event) {
        if ((event.getCause() != TeleportCause.COMMAND && event.getCause() != TeleportCause.PLUGIN) || !locked(event.getPlayer())) return;
        event.setCancelled(true);
        send(event.getPlayer(), "&cTeleporte bloqueado por combate ou dano recente.");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        cancel(event.getPlayer(), "&cO teleporte em espera foi cancelado.");
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        pending.remove(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        pending.remove(id);
    }

    public static boolean safeBase(Location target) {
        Block feet = target.getBlock();
        Block head = feet.getRelative(BlockFace.UP);
        Block floor = feet.getRelative(BlockFace.DOWN);
        return feet.isPassable() && !feet.isLiquid() && !hot(feet) && head.isPassable() && !head.isLiquid() && !hot(head)
                && floor.getType().isSolid() && !hot(floor);
    }

    private static boolean hot(Block block) {
        return switch (block.getType()) {
            case FIRE, SOUL_FIRE, LAVA, MAGMA_BLOCK, CACTUS, CAMPFIRE, SOUL_CAMPFIRE, POWDER_SNOW, SWEET_BERRY_BUSH, WITHER_ROSE, POINTED_DRIPSTONE -> true;
            default -> false;
        };
    }

    private void arrive(Request request, Location target) {
        if (!current(request)) return;
        if (target == null) {
            cancel(request.player, "&cO destino não está disponível.");
            return;
        }
        if (target.getWorld().isChunkLoaded(target.getBlockX() >> 4, target.getBlockZ() >> 4)) {
            finishArrival(request, target, true);
        } else {
            target.getWorld().getChunkAtAsync(target, true).whenComplete((chunk, error) ->
                    finishArrival(request, target, error == null && chunk != null));
        }
    }

    private void finishArrival(Request request, Location target, boolean loaded) {
        if (!current(request)) return;
        Player player = request.player;
        pending.remove(player.getUniqueId(), request);
        if (locked(player) || !request.valid.getAsBoolean() || !loaded || !target.getWorld().getWorldBorder().isInside(target)
                || !safeBase(target) || !player.teleport(target, TeleportCause.COMMAND)) {
            send(player, "&cO teleporte falhou. Verifique se o destino está livre e seguro.");
            return;
        }
        request.arrived.run();
        send(player, "&aVocê chegou em " + request.label + ".");
    }

    private boolean current(Request request) {
        return plugin.isEnabled() && request.player.isOnline() && !request.player.isDead()
                && pending.get(request.player.getUniqueId()) == request;
    }

    private void cancel(Player player, String message) {
        if (pending.remove(player.getUniqueId()) != null) send(player, message);
    }

    private void send(Player player, String message) {
        player.sendMessage(text.legacy(message));
    }

    @FunctionalInterface
    public interface Destination {
        void resolve(BooleanSupplier active, Consumer<Location> target);
    }

    private static final class Request {
        private final Player player;
        private final Location origin;
        private final String label;
        private final long ready;
        private final BooleanSupplier valid;
        private final Destination destination;
        private final Runnable arrived;
        private long searchDeadline;
        private long shownSeconds;

        private Request(Player player, Location origin, String label, long ready, BooleanSupplier valid, Destination destination, Runnable arrived) {
            this.player = player;
            this.origin = origin;
            this.label = label;
            this.ready = ready;
            this.valid = valid;
            this.destination = destination;
            this.arrived = arrived;
        }
    }
}
