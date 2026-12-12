package dev.pxxdro.tiers.land.rp;

import dev.pxxdro.tiers.land.config.LobbyConfig;
import dev.pxxdro.tiers.land.data.LobbyPlayerManager;
import dev.pxxdro.tiers.land.tab.TabManager;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class TextRenderer {

    private static final NumberFormat NUMBER_FORMAT = NumberFormat.getIntegerInstance(Locale.of("pt", "BR"));
    private static final ZoneId BRASILIA_ZONE = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final LobbyConfig config;
    private final RPEngineHook rpHook;
    private final LobbyPlayerManager playerManager;
    private TabManager tabManager;

    public TextRenderer(LobbyConfig config, RPEngineHook rpHook, LobbyPlayerManager playerManager) {
        this.config = config;
        this.rpHook = rpHook;
        this.playerManager = playerManager;
    }

    public void setTabManager(TabManager tabManager) {
        this.tabManager = tabManager;
    }

    public Component render(Player player, String raw) {
        return rpHook.toComponent(resolvePlaceholders(player, raw));
    }

    public Component renderLogoOrFallback(Player player, String iconLine, String fallback) {
        String resolved = resolvePlaceholders(player, iconLine);
        if (resolved.contains(":") && !rpHook.isAvailable()) {
            return rpHook.toComponent(resolvePlaceholders(player, fallback));
        }
        if (iconLine != null && iconLine.trim().startsWith(":") && iconLine.trim().endsWith(":")
                && !rpHook.hasIcon(iconLine)) {
            return rpHook.toComponent(resolvePlaceholders(player, fallback));
        }
        return rpHook.toComponent(resolved);
    }

    public String resolvePlaceholders(Player player, String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        LobbyPlayerManager.PlayerData data = playerManager.get(player);
        int online = Bukkit.getOnlinePlayers().size();
        int max = Bukkit.getMaxPlayers();
        ZonedDateTime now = ZonedDateTime.now(BRASILIA_ZONE);
        String groupTag = resolveGroupTag(player);

        String out = raw
                .replace("%player%", player.getName())
                .replace("%level%", String.valueOf(data.getLevel()))
                .replace("%xp%", String.valueOf(data.getXp()))
                .replace("%max_xp%", String.valueOf(data.getMaxXp()))
                .replace("%progress_bar%", buildProgressBar(data.getXp(), data.getMaxXp()))
                .replace("%coins%", NUMBER_FORMAT.format(data.getCoins()))
                .replace("%online%", String.valueOf(online))
                .replace("%max%", String.valueOf(max))
                .replace("%ping%", String.valueOf(player.getPing()))
                .replace("%domain%", config.getDomain())
                .replace("%region%", config.getRegion())
                .replace("%versions%", config.getVersions())
                .replace("%lobby_id%", config.getLobbyId())
                .replace("%date%", DATE_FMT.format(now))
                .replace("%time%", TIME_FMT.format(now))
                .replace("%group_tag%", groupTag)
                .replace("<head>", rpHook.playerHead(player))
                .replace("%player_head%", rpHook.playerHead(player));

        if (data.isEnglish()) {
            out = out
                    .replace("Nível:", "Level:")
                    .replace("Grupo:", "Group:")
                    .replace("Jogadores:", "Players:")
                    .replace("Bem-vindo ao Lobby!", "Welcome to the Lobby!");
        }

        return rpHook.applyPlaceholderApi(player, out);
    }

    private String resolveGroupTag(Player player) {
        String memberLabel = playerManager.get(player).isEnglish() ? "&7Member" : "&7Membro";
        if (tabManager == null) {
            return memberLabel;
        }
        LobbyConfig.RankEntry rank = tabManager.resolveRank(player);
        if ("membro".equalsIgnoreCase(rank.id())) {
            return memberLabel;
        }
        String prefix = tabManager.resolveRankPrefix(rank, player).trim();
        return prefix.isEmpty() ? memberLabel : prefix;
    }

    public String buildProgressBar(int xp, int maxXp) {
        int total = config.getProgressBarLength();
        double ratio = maxXp <= 0 ? 0.0 : Math.min(1.0, Math.max(0.0, (double) xp / maxXp));
        int filled = (int) Math.round(ratio * total);
        String symbol = config.getProgressBarSymbol();

        StringBuilder sb = new StringBuilder();
        if (filled > 0) {
            sb.append(config.getProgressBarFilledColor());
            sb.append(symbol.repeat(filled));
        }
        if (filled < total) {
            sb.append(config.getProgressBarEmptyColor());
            sb.append(symbol.repeat(total - filled));
        }
        return sb.toString();
    }
}
