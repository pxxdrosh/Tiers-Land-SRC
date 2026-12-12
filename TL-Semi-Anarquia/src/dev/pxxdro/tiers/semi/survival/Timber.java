package dev.pxxdro.tiers.semi.survival;

import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class Timber implements Listener {
    private final JavaPlugin plugin;
    private final boolean enabled;
    private final int limit;
    private final Set<UUID> processing = new HashSet<>();

    public Timber(JavaPlugin plugin) {
        this.plugin = plugin;
        enabled = plugin.getConfig().getBoolean("timber.enabled", true);
        limit = Math.clamp(plugin.getConfig().getInt("timber.max-logs", 96), 2, 192);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Block root = event.getBlock();
        Material wood = root.getType();
        Material tool = player.getInventory().getItemInMainHand().getType();
        if (!enabled || processing.contains(player.getUniqueId()) || player.getGameMode() != GameMode.SURVIVAL
                || !tool.name().endsWith("_AXE") || !Tag.LOGS.isTagged(wood) || !wood.name().endsWith("_LOG")
                || wood.name().startsWith("STRIPPED_")) return;
        List<Block> logs = findTree(root, wood);
        if (logs.isEmpty()) return;
        int slot = player.getInventory().getHeldItemSlot();
        plugin.getServer().getScheduler().runTask(plugin, () -> fell(player, root, logs, wood, tool, slot));
    }

    private void fell(Player player, Block root, List<Block> logs, Material wood, Material tool, int slot) {
        if (!player.isOnline() || !player.getWorld().equals(root.getWorld()) || root.getType() == wood
                || player.getGameMode() != GameMode.SURVIVAL) return;
        UUID id = player.getUniqueId();
        processing.add(id);
        try {
            for (Block log : logs) {
                if (player.getInventory().getHeldItemSlot() != slot || player.getInventory().getItemInMainHand().getType() != tool) break;
                if (log.getType() == wood && !player.breakBlock(log)) break;
            }
        } finally {
            processing.remove(id);
        }
    }

    private List<Block> findTree(Block root, Material wood) {
        World world = root.getWorld();
        ArrayDeque<Block> queue = new ArrayDeque<>();
        Set<Block> visited = new HashSet<>();
        List<Block> logs = new ArrayList<>();
        boolean leavesFound = false;
        queue.add(root);
        visited.add(root);
        while (!queue.isEmpty()) {
            Block log = queue.removeFirst();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int x = log.getX() + dx;
                        int y = log.getY() + dy;
                        int z = log.getZ() + dz;
                        if (y < root.getY() || y >= world.getMaxHeight() || Math.abs(x - root.getX()) > 6
                                || Math.abs(z - root.getZ()) > 6 || !world.isChunkLoaded(x >> 4, z >> 4)) continue;
                        Block neighbor = world.getBlockAt(x, y, z);
                        if (!visited.add(neighbor)) continue;
                        if (neighbor.getType() == wood) {
                            if (logs.size() + 1 >= limit) return List.of();
                            logs.add(neighbor);
                            queue.addLast(neighbor);
                        } else if (y >= root.getY() + 2 && Tag.LEAVES.isTagged(neighbor.getType())
                                && neighbor.getBlockData() instanceof Leaves leaves && !leaves.isPersistent()) {
                            leavesFound = true;
                        }
                    }
                }
            }
        }
        return leavesFound ? logs : List.of();
    }
}
