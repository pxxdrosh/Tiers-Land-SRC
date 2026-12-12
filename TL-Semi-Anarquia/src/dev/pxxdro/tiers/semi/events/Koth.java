package dev.pxxdro.tiers.semi.events;

import dev.pxxdro.tiers.semi.pvp.Combat;
import dev.pxxdro.tiers.semi.pvp.PvpLedger;
import dev.pxxdro.tiers.semi.rp.PackText;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

public final class Koth {
    private final JavaPlugin plugin;
    private final PackText text;
    private final PvpLedger ledger;
    private final Combat combat;
    private final boolean automatic;
    private final String worldName;
    private final int offsetX;
    private final int offsetZ;
    private final int radius;
    private final int verticalRadius;
    private final int duration;
    private final int capture;
    private final int reward;
    private final long interval;
    private long nextStart;
    private Object preparation;
    private Match active;

    public Koth(JavaPlugin plugin, PackText text, PvpLedger ledger, Combat combat) {
        this.plugin = plugin;
        this.text = text;
        this.ledger = ledger;
        this.combat = combat;
        ConfigurationSection config = plugin.getConfig();
        automatic = config.getBoolean("koth.enabled", true);
        worldName = config.getString("koth.world", "world");
        offsetX = Math.clamp(config.getInt("koth.offset-x", 120), -1_000_000, 1_000_000);
        offsetZ = Math.clamp(config.getInt("koth.offset-z", 0), -1_000_000, 1_000_000);
        radius = Math.clamp(config.getInt("koth.radius", 12), 1, 150);
        verticalRadius = Math.clamp(config.getInt("koth.vertical-radius", 12), 1, 150);
        capture = Math.clamp(config.getInt("koth.capture-seconds", 60), 1, 3600);
        duration = Math.max(capture, config.getInt("koth.duration-seconds", 600));
        reward = Math.max(0, config.getInt("koth.reward-credits", 300));
        interval = Math.max(1L, config.getInt("koth.interval-minutes", 90)) * 60;
        nextStart = EventTime.now() + Math.max(1L, config.getInt("koth.first-start-minutes", 15)) * 60;
    }

    public void start(Consumer<String> reply) {
        if (active != null || preparation != null) {
            reply.accept("&cJá existe um KOTH ativo ou em preparação.");
            return;
        }
        ConfigurationSection fixed = plugin.getConfig().getConfigurationSection("koth.center");
        World world = Bukkit.getWorld(fixed == null ? worldName : fixed.getString("world", worldName));
        if (world == null) {
            reply.accept("&cO mundo do KOTH está indisponível.");
            return;
        }
        Location spawn = world.getSpawnLocation();
        Location candidate = fixed == null ? spawn.clone().add(offsetX, 0, offsetZ)
                : new Location(world, fixed.getDouble("x"), fixed.getDouble("y"), fixed.getDouble("z"));
        int x = candidate.getBlockX();
        int z = candidate.getBlockZ();
        if (!world.getWorldBorder().isInside(candidate) || combat.protectedSpawn(candidate)) {
            reply.accept("&cO centro do KOTH precisa ficar dentro da borda e fora do spawn protegido.");
            return;
        }
        Object ticket = new Object();
        preparation = ticket;
        nextStart = EventTime.now() + interval;
        world.getChunkAtAsync(x >> 4, z >> 4, true).whenComplete((chunk, error) -> {
            if (preparation != ticket || !plugin.isEnabled()) return;
            preparation = null;
            if (error != null || chunk == null) {
                reply.accept("&cNão foi possível carregar a região do KOTH.");
                return;
            }
            Location center = fixed != null ? candidate : world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES)
                    .getLocation().add(0.5, 1, 0.5);
            BossBar bar = BossBar.bossBar(text.legacy("&d&lKOTH"), 0, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
            active = new Match(center, EventTime.now() + duration, bar);
            Bukkit.broadcast(text.legacy("&8[&dKOTH&8] &fDisputa aberta em &d" + EventTime.coordinates(center)
                    + "&f. Controle a região por &d" + capture + "s &fpara ganhar &6" + reward + " créditos&f."));
        });
    }

    public void setCenter(Player player, Consumer<String> reply) {
        Location at = player.getLocation();
        if (combat.protectedSpawn(at) || !at.getWorld().getWorldBorder().isInside(at)) {
            reply.accept("&cO ponto precisa ficar dentro da borda e fora do spawn protegido.");
            return;
        }
        ConfigurationSection config = plugin.getConfig();
        config.set("koth.center.world", at.getWorld().getName());
        config.set("koth.center.x", at.getX());
        config.set("koth.center.y", at.getY());
        config.set("koth.center.z", at.getZ());
        plugin.saveConfig();
        reply.accept("&aCentro dos próximos KOTHs salvo em &f" + EventTime.coordinates(at) + "&a.");
    }

    public void tick(long now) {
        Match match = active;
        if (match == null) {
            if (automatic && preparation == null && now >= nextStart && !Bukkit.getOnlinePlayers().isEmpty()) {
                nextStart = now + interval;
                start(message -> plugin.getLogger().warning(message));
            }
            return;
        }
        if (now >= match.ends) {
            stop("&7O KOTH terminou sem vencedor.");
            return;
        }

        List<Player> contenders = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean sameWorld = player.getWorld().equals(match.center.getWorld());
            if (sameWorld) player.showBossBar(match.bar);
            else player.hideBossBar(match.bar);
            if (sameWorld && inZone(player, match.center)) contenders.add(player);
        }
        if (contenders.isEmpty()) {
            match.controller = null;
            match.progress = 0;
            match.bar.name(text.legacy("&d&lKOTH &8· &7Zona livre &8· &f" + EventTime.duration(match.ends - now)));
        } else if (contenders.size() > 1) {
            if (contenders.stream().noneMatch(player -> player.getUniqueId().equals(match.controller))) {
                match.controller = null;
                match.progress = 0;
            }
            match.bar.name(text.legacy("&d&lKOTH &8· &cZona contestada &8· &f" + contenders.size() + " jogadores"));
        } else {
            Player controller = contenders.getFirst();
            if (!controller.getUniqueId().equals(match.controller)) {
                match.controller = controller.getUniqueId();
                match.progress = 0;
            }
            match.progress++;
            if (match.progress >= capture) {
                var paid = ledger.award(controller.getUniqueId(), reward);
                if (paid.isEmpty()) {
                    match.progress = capture - 1;
                    match.bar.name(text.legacy("&d&lKOTH &8· &eAguardando o saldo ficar disponível"));
                    return;
                }
                stop("&f" + controller.getName() + " &7conquistou o KOTH e ganhou &6" + paid.getAsLong() + " créditos&7!");
                return;
            }
            match.bar.name(text.legacy("&d&lKOTH &8· &f" + controller.getName() + " &8· &d" + match.progress + "/" + capture + "s"));
        }
        match.bar.progress((float) match.progress / capture);
    }

    public boolean stop(String announcement) {
        boolean running = active != null || preparation != null;
        preparation = null;
        if (active != null) {
            BossBar bar = active.bar;
            Bukkit.getOnlinePlayers().forEach(player -> player.hideBossBar(bar));
            active = null;
        }
        if (running && announcement != null) Bukkit.broadcast(text.legacy("&8[&dKOTH&8] " + announcement));
        return running;
    }

    public String status(long now) {
        if (active != null) return "&fAtivo em &d" + EventTime.coordinates(active.center) + " &8· &f" + EventTime.duration(active.ends - now);
        if (preparation != null) return "&ePreparando região";
        return automatic ? "&7Próximo em &f" + EventTime.duration(nextStart - now) : "&7Agendamento desligado";
    }

    private boolean inZone(Player player, Location center) {
        if (player.isDead() || (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE)) return false;
        Location at = player.getLocation();
        return Math.abs(at.getX() - center.getX()) <= radius && Math.abs(at.getZ() - center.getZ()) <= radius
                && Math.abs(at.getY() - center.getY()) <= verticalRadius && !combat.protectedSpawn(at);
    }

    private static final class Match {
        private final Location center;
        private final long ends;
        private final BossBar bar;
        private UUID controller;
        private int progress;

        private Match(Location center, long ends, BossBar bar) {
            this.center = center;
            this.ends = ends;
            this.bar = bar;
        }
    }
}
