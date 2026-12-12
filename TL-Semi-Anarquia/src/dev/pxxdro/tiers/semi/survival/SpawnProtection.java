package dev.pxxdro.tiers.semi.survival;

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent;
import dev.pxxdro.tiers.semi.teleport.RandomTeleport;
import dev.pxxdro.tiers.semi.teleport.SafeSurface;
import dev.pxxdro.tiers.semi.teleport.WarmupTeleports;
import io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

public final class SpawnProtection implements Listener {
    private static final int SEARCH_SECONDS = 8;
    private final JavaPlugin plugin;
    private final RandomTeleport rtp;
    private final SafeSurface surface;
    private final Map<UUID, Object> pending = new HashMap<>();

    public SpawnProtection(JavaPlugin plugin, RandomTeleport rtp, SafeSurface surface) {
        this.plugin = plugin;
        this.rtp = rtp;
        this.surface = surface;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onFirstSpawn(AsyncPlayerSpawnLocationEvent event) {
        if (!event.isNewPlayer()) return;
        if (plugin.getServer().isPrimaryThread()) {
            Location fallback = surface.nearbyLoaded(event.getSpawnLocation());
            if (fallback != null) event.setSpawnLocation(fallback);
            return;
        }

        var target = new CompletableFuture<Location>();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (target.isDone()) return;
            try {
                rtp.findSpawn(() -> !target.isDone(), target::complete);
            } catch (RuntimeException error) {
                target.completeExceptionally(error);
            }
        });
        try {
            Location safe = target.get(SEARCH_SECONDS, TimeUnit.SECONDS);
            if (safe != null) event.setSpawnLocation(safe);
        } catch (TimeoutException ignored) {
            target.cancel(false);
        } catch (InterruptedException interrupted) {
            target.cancel(false);
            Thread.currentThread().interrupt();
        } catch (ExecutionException error) {
            plugin.getLogger().log(Level.WARNING, "Falha ao procurar local para o primeiro nascimento.", error.getCause());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        if (event.getRespawnReason() != PlayerRespawnEvent.RespawnReason.DEATH) return;
        Location at = event.getRespawnLocation();
        boolean loaded = at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4);
        if (loaded && at.getWorld().getWorldBorder().isInside(at) && WarmupTeleports.safeBase(at)) return;
        Location fallback = surface.nearbyLoaded(at);
        if (fallback != null) event.setRespawnLocation(fallback);
    }

    @EventHandler
    public void afterRespawn(PlayerPostRespawnEvent event) {
        if (event.getRespawnReason() != PlayerRespawnEvent.RespawnReason.DEATH) return;
        Player player = event.getPlayer();
        player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 15 * 20, 4, false, false, true));
        UUID id = player.getUniqueId();
        Object request = new Object();
        pending.put(id, request);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> pending.remove(id, request), SEARCH_SECONDS * 20L);
        plugin.getServer().getScheduler().runTask(plugin, () -> rtp.findSpawn(
                () -> pending.get(id) == request && player.isOnline() && !player.isDead(), safe -> {
                    if (pending.remove(id, request) && safe != null) player.teleport(safe, PlayerTeleportEvent.TeleportCause.PLUGIN);
                }));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        pending.remove(event.getEntity().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        pending.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pending.remove(event.getPlayer().getUniqueId());
    }
}
