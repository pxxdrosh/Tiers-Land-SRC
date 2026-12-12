package dev.pxxdro.tiers.semi.teleport;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class SafeSurface {
    private static final Set<Material> UNSAFE = EnumSet.of(Material.MAGMA_BLOCK, Material.CAMPFIRE,
            Material.SOUL_CAMPFIRE, Material.CACTUS, Material.POWDER_SNOW, Material.POINTED_DRIPSTONE,
            Material.WITHER_ROSE, Material.SWEET_BERRY_BUSH, Material.FIRE, Material.SOUL_FIRE);
    private final JavaPlugin plugin;

    public SafeSurface(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void find(World world, int radius, int attempts, BooleanSupplier active, Predicate<Location> allowed,
                     Consumer<Location> result) {
        Bounds bounds = Bounds.atSpawn(world, radius);
        search(world, bounds, attempts, active, allowed, result);
    }

    public Location findLoaded(World world, int radius, Predicate<Location> allowed) {
        Bounds bounds = Bounds.atSpawn(world, radius);
        if (bounds.minX > bounds.maxX || bounds.minZ > bounds.maxZ) return null;
        Chunk[] chunks = world.getLoadedChunks();
        if (chunks.length == 0) return null;
        var random = ThreadLocalRandom.current();
        int start = random.nextInt(chunks.length);
        int checked = 0;
        for (int i = 0; i < chunks.length && checked < 12; i++) {
            Chunk chunk = chunks[(start + i) % chunks.length];
            int x = chunk.getX() << 4;
            int z = chunk.getZ() << 4;
            if (x > bounds.maxX || x + 15 < bounds.minX || z > bounds.maxZ || z + 15 < bounds.minZ || !chunk.isLoaded()) continue;
            checked++;
            int sampleX = random.nextInt(Math.max(x, bounds.minX), Math.min(x + 15, bounds.maxX) + 1);
            int sampleZ = random.nextInt(Math.max(z, bounds.minZ), Math.min(z + 15, bounds.maxZ) + 1);
            Location safe = sampleChunk(world, bounds, sampleX, sampleZ, allowed);
            if (safe != null) return safe;
        }
        return null;
    }

    public Location nearbyLoaded(Location center) {
        World world = center.getWorld();
        for (int distance = 0; distance <= 8; distance++) {
            for (int dx = -distance; dx <= distance; dx++) {
                for (int dz = -distance; dz <= distance; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != distance) continue;
                    int x = center.getBlockX() + dx;
                    int z = center.getBlockZ() + dz;
                    Location candidate = loadedSurface(world, x, z);
                    if (candidate != null) return candidate;
                }
            }
        }
        return null;
    }

    public Location loadedSurface(World world, int x, int z) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return null;
        Location candidate = location(world, x, z);
        return candidate != null && world.getWorldBorder().isInside(candidate) ? candidate : null;
    }

    public int loadedStep(Location at) {
        World world = at.getWorld();
        int x = at.getBlockX();
        int z = at.getBlockZ();
        if (!world.isChunkLoaded(x >> 4, z >> 4) || !world.getWorldBorder().isInside(at)) return Integer.MIN_VALUE;
        for (int y = at.getBlockY() - 1; y <= at.getBlockY() + 1; y++) {
            if (y > world.getMinHeight() && y + 1 < world.getMaxHeight() && canStand(world.getBlockAt(x, y - 1, z))) return y;
        }
        return Integer.MIN_VALUE;
    }

    private void search(World world, Bounds bounds, int attempts, BooleanSupplier active, Predicate<Location> allowed,
                        Consumer<Location> result) {
        if (!active.getAsBoolean()) return;
        if (attempts <= 0 || bounds.minX > bounds.maxX || bounds.minZ > bounds.maxZ) {
            result.accept(null);
            return;
        }

        ThreadLocalRandom random = ThreadLocalRandom.current();
        int x = random.nextInt(bounds.minX, bounds.maxX + 1);
        int z = random.nextInt(bounds.minZ, bounds.maxZ + 1);
        world.getChunkAtAsync(x >> 4, z >> 4, true).whenComplete((chunk, error) -> onServer(() -> {
            if (!active.getAsBoolean()) return;
            if (error != null && attempts == 1) plugin.getLogger().warning("Falha ao carregar terreno: " + error.getMessage());
            Location safe = chunk == null || error != null || !world.isChunkLoaded(x >> 4, z >> 4)
                    ? null : sampleChunk(world, bounds, x, z, allowed);
            if (safe != null) result.accept(safe);
            else search(world, bounds, attempts - 1, active, allowed, result);
        }));
    }

    private Location sampleChunk(World world, Bounds bounds, int x, int z, Predicate<Location> allowed) {
        int chunkX = (x >> 4) << 4;
        int chunkZ = (z >> 4) << 4;
        WorldBorder border = world.getWorldBorder();
        for (int i = 0; i < 8; i++) {
            int testX = chunkX + ((x + i * 5) & 15);
            int testZ = chunkZ + ((z + i * 7) & 15);
            if (testX < bounds.minX || testX > bounds.maxX || testZ < bounds.minZ || testZ > bounds.maxZ) continue;
            Location candidate = location(world, testX, testZ);
            if (candidate != null && border.isInside(candidate) && allowed.test(candidate)) return candidate;
        }
        return null;
    }

    private Location location(World world, int x, int z) {
        Block floor = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        if (floor.isEmpty() && floor.getY() > world.getMinHeight()) floor = floor.getRelative(BlockFace.DOWN);
        if (floor.getY() + 2 >= world.getMaxHeight() || floor.getY() < world.getMinHeight() || !canStand(floor)) return null;
        return new Location(world, x + 0.5, floor.getY() + 1, z + 0.5);
    }

    private static boolean canStand(Block floor) {
        if (floor.isEmpty() || floor.isLiquid() || UNSAFE.contains(floor.getType())
                || !clear(floor.getRelative(BlockFace.UP)) || !clear(floor.getRelative(0, 2, 0))) return false;
        var data = floor.getBlockData();
        return data.isFaceSturdy(BlockFace.UP, BlockSupport.FULL)
                && !(data instanceof Waterlogged water && water.isWaterlogged());
    }

    private static boolean clear(Block block) {
        return block.isEmpty() || (block.isPassable() && !block.isLiquid() && !UNSAFE.contains(block.getType())
                && !(block.getBlockData() instanceof Waterlogged water && water.isWaterlogged()));
    }

    private void onServer(Runnable callback) {
        if (!plugin.isEnabled()) return;
        if (Bukkit.isPrimaryThread()) callback.run();
        else Bukkit.getScheduler().runTask(plugin, callback);
    }

    private record Bounds(int minX, int maxX, int minZ, int maxZ) {
        static Bounds atSpawn(World world, int radius) {
            Location spawn = world.getSpawnLocation();
            WorldBorder border = world.getWorldBorder();
            Location center = border.getCenter();
            double half = border.getSize() / 2;
            return new Bounds(
                    Math.max(spawn.getBlockX() - radius, (int) Math.ceil(center.getX() - half)),
                    Math.min(spawn.getBlockX() + radius, (int) Math.floor(center.getX() + half - 1)),
                    Math.max(spawn.getBlockZ() - radius, (int) Math.ceil(center.getZ() - half)),
                    Math.min(spawn.getBlockZ() + radius, (int) Math.floor(center.getZ() + half - 1))
            );
        }
    }
}
