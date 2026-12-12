package dev.pxxdro.tiers.semi.events;

import org.bukkit.Location;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

public final class EventTime {
    private EventTime() {}

    public static long now() {
        return TimeUnit.NANOSECONDS.toSeconds(System.nanoTime());
    }

    public static String duration(long seconds) {
        long value = Math.max(0, seconds);
        return String.format(Locale.ROOT, "%dm %02ds", value / 60, value % 60);
    }

    public static String coordinates(Location location) {
        return location.getWorld().getName() + " " + location.getBlockX() + " " + location.getBlockY() + " " + location.getBlockZ();
    }
}
