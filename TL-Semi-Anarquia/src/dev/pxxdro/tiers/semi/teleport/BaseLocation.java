package dev.pxxdro.tiers.semi.teleport;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.util.UUID;

public record BaseLocation(UUID world, double x, double y, double z, float yaw, float pitch) {
    public static BaseLocation from(Location location) {
        return new BaseLocation(location.getWorld().getUID(), location.getX(), location.getY(), location.getZ(),
                location.getYaw(), location.getPitch());
    }

    public String encode() {
        return world + ";" + x + ";" + y + ";" + z + ";" + yaw + ";" + pitch;
    }

    public static BaseLocation decode(String value) {
        if (value == null) return null;
        String[] fields = value.split(";", -1);
        if (fields.length != 6) throw new IllegalArgumentException("Coordenadas de base inválidas.");
        BaseLocation base = new BaseLocation(UUID.fromString(fields[0]), Double.parseDouble(fields[1]),
                Double.parseDouble(fields[2]), Double.parseDouble(fields[3]), Float.parseFloat(fields[4]), Float.parseFloat(fields[5]));
        if (!Double.isFinite(base.x) || !Double.isFinite(base.y) || !Double.isFinite(base.z)
                || !Float.isFinite(base.yaw) || !Float.isFinite(base.pitch)) throw new IllegalArgumentException("Coordenadas de base inválidas.");
        return base;
    }

    public Location resolve() {
        World loaded = Bukkit.getWorld(world);
        return loaded == null ? null : new Location(loaded, x, y, z, yaw, pitch);
    }
}
