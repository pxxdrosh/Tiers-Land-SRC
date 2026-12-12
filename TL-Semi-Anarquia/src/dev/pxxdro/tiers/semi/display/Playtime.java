package dev.pxxdro.tiers.semi.display;

import org.bukkit.NamespacedKey;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class Playtime {
    private final NamespacedKey key;
    private final Map<UUID, Session> sessions = new HashMap<>();

    public Playtime(Plugin plugin) {
        key = new NamespacedKey(plugin, "playtime_millis");
    }

    void start(Player player) {
        session(player, System.nanoTime());
    }

    String display(Player player) {
        long now = System.nanoTime();
        long millis = save(player, session(player, now), now);
        return format(millis);
    }

    void end(Player player) {
        Session session = sessions.remove(player.getUniqueId());
        if (session != null) save(player, session, System.nanoTime());
    }

    private Session session(Player player, long now) {
        return sessions.computeIfAbsent(player.getUniqueId(), id -> {
            long savedMillis = player.getPersistentDataContainer().getOrDefault(key, PersistentDataType.LONG, 0L);
            long vanillaMillis = Math.max(0, player.getStatistic(Statistic.PLAY_ONE_MINUTE)) * 50L;
            return new Session(Math.max(savedMillis, vanillaMillis), now);
        });
    }

    private long save(Player player, Session session, long now) {
        long millis = session.totalAt(now);
        player.getPersistentDataContainer().set(key, PersistentDataType.LONG, millis);
        return millis;
    }

    static String format(long millis) {
        long seconds = Math.max(0, millis) / 1000;
        long days = seconds / 86400;
        long hours = (seconds / 3600) % 24;
        long minutes = (seconds / 60) % 60;
        String elapsed = minutes + "m " + (seconds % 60) + "s";
        if (days > 0) return days + "d " + hours + "h " + elapsed;
        if (hours > 0) return hours + "h " + elapsed;
        return minutes > 0 ? elapsed : (seconds % 60) + "s";
    }

    record Session(long initialMillis, long startedAt) {
        long totalAt(long now) {
            long elapsed = TimeUnit.NANOSECONDS.toMillis(Math.max(0, now - startedAt));
            return initialMillis + elapsed;
        }
    }
}
