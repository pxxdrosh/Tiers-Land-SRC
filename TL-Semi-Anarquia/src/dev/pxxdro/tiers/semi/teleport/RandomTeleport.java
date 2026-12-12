package dev.pxxdro.tiers.semi.teleport;

import dev.pxxdro.tiers.semi.pvp.Combat;
import dev.pxxdro.tiers.semi.rp.PackText;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class RandomTeleport implements BasicCommand {
    private final PackText text;
    private final Combat combat;
    private final SafeSurface surface;
    private final WarmupTeleports warmup;
    private final String worldName;
    private final int radius;
    private final int attempts;
    private final int warmupSeconds;

    public RandomTeleport(JavaPlugin plugin, PackText text, Combat combat, SafeSurface surface, WarmupTeleports warmup) {
        this.text = text;
        this.combat = combat;
        this.surface = surface;
        this.warmup = warmup;
        worldName = plugin.getConfig().getString("rtp.world", "world");
        radius = Math.clamp(plugin.getConfig().getInt("rtp.radius", 4000), 1, 29_999_980);
        attempts = Math.clamp(plugin.getConfig().getInt("rtp.attempts", 24), 1, 128);
        warmupSeconds = Math.clamp(plugin.getConfig().getInt("rtp.warmup-seconds", 3), 1, 120);
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        if (!(source.getSender() instanceof Player player)) {
            source.getSender().sendMessage(text.legacy("&cApenas jogadores podem usar /rtp."));
            return;
        }
        if (args.length != 0) {
            player.sendMessage(text.legacy("&cUse /rtp."));
            return;
        }
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            player.sendMessage(text.legacy("&cO mundo do RTP (" + worldName + ") está indisponível."));
            return;
        }
        warmup.requestAfter(player, "um local aleatório", warmupSeconds, () -> true, (active, result) -> findOutsideSpawn(world, active, target -> {
                    if (target != null) {
                        target.setYaw(player.getLocation().getYaw());
                        target.setPitch(player.getLocation().getPitch());
                    }
                    result.accept(target);
                }));
    }

    public void findSpawn(BooleanSupplier active, Consumer<Location> result) {
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            result.accept(null);
            return;
        }
        findOutsideSpawn(world, active, target -> result.accept(target != null ? target : surface.nearbyLoaded(world.getSpawnLocation())));
    }

    private void findOutsideSpawn(World world, BooleanSupplier active, Consumer<Location> result) {
        if (!active.getAsBoolean()) return;
        Location loaded = surface.findLoaded(world, radius, location -> !combat.protectedSpawn(location));
        if (loaded != null) {
            result.accept(loaded);
            return;
        }
        surface.find(world, radius, attempts, active, location -> !combat.protectedSpawn(location), result);
    }
}
