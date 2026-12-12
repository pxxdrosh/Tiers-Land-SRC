package dev.pxxdro.tiers.land.ui;

import dev.pxxdro.tiers.land.config.LobbyConfig;
import dev.pxxdro.tiers.land.rp.TextRenderer;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class WelcomeAndBarManager {

    private final JavaPlugin plugin;
    private final LobbyConfig config;
    private final TextRenderer renderer;
    private final Map<UUID, BossBar> playerBars = new ConcurrentHashMap<>();
    private BukkitTask barTask;
    private int frameIndex = 0;

    public WelcomeAndBarManager(JavaPlugin plugin, LobbyConfig config, TextRenderer renderer) {
        this.plugin = plugin;
        this.config = config;
        this.renderer = renderer;
    }

    public void start() {
        stop();
        if (!config.isBossBarEnabled() || config.getBossBarFrames().isEmpty()) {
            return;
        }
        long interval = config.getBossBarIntervalTicks();
        this.barTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            List<String> frames = config.getBossBarFrames();
            if (frames.isEmpty()) {
                return;
            }
            String rawFrame = frames.get(frameIndex % frames.size());
            frameIndex = (frameIndex + 1) % frames.size();
            for (Player player : Bukkit.getOnlinePlayers()) {
                updateBossBar(player, rawFrame);
            }
        }, 0L, interval);
    }

    public void stop() {
        if (barTask != null) {
            barTask.cancel();
            barTask = null;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            removeBossBar(player);
        }
        playerBars.clear();
    }

    public void showOnJoin(Player player) {
        if (config.isBossBarEnabled() && !config.getBossBarFrames().isEmpty()) {
            updateBossBar(player, config.getBossBarFrames().get(0));
        }
    }

    public void removeBossBar(Player player) {
        BossBar bar = playerBars.remove(player.getUniqueId());
        if (bar != null) {
            player.hideBossBar(bar);
        }
    }

    private void updateBossBar(Player player, String rawFrame) {
        Component text = renderer.render(player, rawFrame);
        BossBar bar = playerBars.get(player.getUniqueId());
        BossBar.Color color = parseColor(config.getBossBarColor());
        BossBar.Overlay overlay = parseOverlay(config.getBossBarOverlay());

        if (bar == null) {
            bar = BossBar.bossBar(text, config.getBossBarProgress(), color, overlay);
            playerBars.put(player.getUniqueId(), bar);
            player.showBossBar(bar);
        } else {
            bar.name(text);
            bar.color(color);
            bar.overlay(overlay);
            bar.progress(config.getBossBarProgress());
        }
    }

    private void playWelcomeAnimation(Player player) {
        String text = config.getWelcomeTitleText();
        if (text == null || text.isEmpty()) {
            return;
        }
        TextColor c1 = parseHexColor(config.getWelcomePrimaryColor(), 0x00E5FF);
        TextColor c2 = parseHexColor(config.getWelcomeSecondaryColor(), 0xFFFFFF);
        Component subtitle = renderer.render(player, config.getWelcomeSubtitle());

        int stepsPerSweep = Math.max(8, text.length() * 2 + 4);
        int totalFrames = stepsPerSweep * config.getWelcomeCycles() + 1;
        long period = config.getWelcomeFrameTicks();

        final int[] step = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (!player.isOnline()) {
                task.cancel();
                return;
            }
            int current = step[0]++;
            boolean isLast = current >= totalFrames - 1;
            double phase = isLast ? 0.0 : (double) (current % stepsPerSweep) / (stepsPerSweep - 1);

            Component animatedTitle = buildWaveTitle(text, c1, c2, phase);
            Title.Times times = isLast
                    ? Title.Times.times(Duration.ZERO, Duration.ofMillis(1500), Duration.ofMillis(700))
                    : Title.Times.times(Duration.ZERO, Duration.ofMillis(500), Duration.ZERO);

            player.showTitle(Title.title(animatedTitle, subtitle, times));
            if (isLast) {
                task.cancel();
            }
        }, 0L, period);
    }

    private Component buildWaveTitle(String text, TextColor primary, TextColor secondary, double phase) {
        Component result = Component.empty();
        int len = text.length();
        for (int i = 0; i < len; i++) {
            double charPos = len <= 1 ? 0.5 : (double) i / (len - 1);
            double dist = Math.abs(charPos - phase);
            double blend = Math.max(0.0, 1.0 - dist * 2.2);
            TextColor color = lerpColor(primary, secondary, blend);
            result = result.append(
                    Component.text(String.valueOf(text.charAt(i)), color, TextDecoration.BOLD)
            );
        }
        return result;
    }

    private TextColor lerpColor(TextColor a, TextColor b, double t) {
        int r = (int) Math.round(a.red() + (b.red() - a.red()) * t);
        int g = (int) Math.round(a.green() + (b.green() - a.green()) * t);
        int bl = (int) Math.round(a.blue() + (b.blue() - a.blue()) * t);
        return TextColor.color(
                Math.max(0, Math.min(255, r)),
                Math.max(0, Math.min(255, g)),
                Math.max(0, Math.min(255, bl))
        );
    }

    private TextColor parseHexColor(String hex, int fallback) {
        if (hex == null || hex.isEmpty()) {
            return TextColor.color(fallback);
        }
        TextColor parsed = TextColor.fromHexString(hex.startsWith("#") ? hex : "#" + hex);
        return parsed != null ? parsed : TextColor.color(fallback);
    }

    private BossBar.Color parseColor(String name) {
        try {
            return BossBar.Color.valueOf(name.toUpperCase());
        } catch (Exception ignored) {
            return BossBar.Color.BLUE;
        }
    }

    private BossBar.Overlay parseOverlay(String name) {
        try {
            return BossBar.Overlay.valueOf(name.toUpperCase());
        } catch (Exception ignored) {
            return BossBar.Overlay.PROGRESS;
        }
    }
}
