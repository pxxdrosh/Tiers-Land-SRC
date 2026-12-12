package dev.pxxdro.tiers.land.tab;

import dev.pxxdro.tiers.land.board.ScoreboardManager;
import dev.pxxdro.tiers.land.config.LobbyConfig;
import dev.pxxdro.tiers.land.data.LobbyPlayerManager;
import dev.pxxdro.tiers.land.rp.RPEngineHook;
import dev.pxxdro.tiers.land.rp.TextRenderer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.List;

public final class TabManager {

    private final LobbyConfig config;
    private final RPEngineHook rpHook;
    private final LobbyPlayerManager playerManager;
    private final TextRenderer renderer;
    private final ScoreboardManager scoreboardManager;

    public TabManager(LobbyConfig config, RPEngineHook rpHook, LobbyPlayerManager playerManager, TextRenderer renderer, ScoreboardManager scoreboardManager) {
        this.config = config;
        this.rpHook = rpHook;
        this.playerManager = playerManager;
        this.renderer = renderer;
        this.scoreboardManager = scoreboardManager;
    }

    public void update(Player viewer) {
        if (!config.isTabEnabled()) {
            viewer.sendPlayerListHeaderAndFooter(Component.empty(), Component.empty());
            return;
        }

        Component header = joinLines(viewer, config.getTabHeader(), true);
        Component footer = joinLines(viewer, config.getTabFooter(), false);
        viewer.sendPlayerListHeaderAndFooter(header, footer);

        updatePlayerListEntry(viewer);
        syncTeamsOnBoard(scoreboardManager.getOrCreateBoard(viewer));
    }

    private void updatePlayerListEntry(Player target) {
        LobbyConfig.RankEntry rank = resolveRank(target);
        String prefixRaw = resolveRankPrefix(rank, target);
        String nameColor = resolveNameColor(rank, target);
        Component fullTabName = renderer.render(target, prefixRaw + nameColor + target.getName());
        target.playerListName(fullTabName);
    }

    private void syncTeamsOnBoard(Scoreboard board) {
        for (Player target : Bukkit.getOnlinePlayers()) {
            LobbyConfig.RankEntry rank = resolveRank(target);
            String teamName = formatTeamName(rank);
            Team team = board.getTeam(teamName);
            if (team == null) {
                team = board.registerNewTeam(teamName);
            }
            String prefixRaw = resolveRankPrefix(rank, target);
            team.prefix(renderer.render(target, prefixRaw));
            if (!team.hasEntry(target.getName())) {
                team.addEntry(target.getName());
            }
        }
    }

    public LobbyConfig.RankEntry resolveRank(Player player) {
        if (player.isOp() || player.hasPermission("*")) {
            for (LobbyConfig.RankEntry rank : config.getRanks()) {
                if ("owner".equalsIgnoreCase(rank.id())) {
                    return rank;
                }
            }
        }
        for (LobbyConfig.RankEntry rank : config.getRanks()) {
            if (rank.permission() == null || rank.permission().isEmpty() || player.hasPermission(rank.permission())) {
                return rank;
            }
        }
        return new LobbyConfig.RankEntry("membro", 999, "", "", "", "&7");
    }

    public String resolveRankPrefix(LobbyConfig.RankEntry rank, Player player) {
        if (player != null && !"membro".equalsIgnoreCase(rank.id())) {
            String colorKey = playerManager.get(player).getRankColor();
            if (colorKey != null && !colorKey.isEmpty()) {
                String token = ":last:" + rank.id().toLowerCase() + "_" + colorKey + ":";
                if (rpHook.hasIcon(token)) {
                    return token + " ";
                }
            }
        }
        return resolveRankPrefix(rank);
    }

    public String resolveNameColor(LobbyConfig.RankEntry rank, Player player) {
        if (player != null && !"membro".equalsIgnoreCase(rank.id())) {
            String colorKey = playerManager.get(player).getRankColor();
            if (colorKey != null && !colorKey.isEmpty()) {
                return switch (colorKey) {
                    case "red" -> "&c";
                    case "orange" -> "&6";
                    case "yellow" -> "&e";
                    case "green" -> "&a";
                    case "aqua" -> "&b";
                    case "blue" -> "&9";
                    case "purple" -> "&d";
                    case "pink" -> "&#FF55AA";
                    case "rainbow" -> "&#FF55FF";
                    default -> rank.nameColor();
                };
            }
        }
        return rank.nameColor();
    }

    public String resolveRankPrefix(LobbyConfig.RankEntry rank) {
        String prefix = rank.prefix();
        if (prefix != null && !prefix.isEmpty()) {
            String trimmed = prefix.trim();
            if (trimmed.startsWith(":") && trimmed.contains(":") && !rpHook.isAvailable()) {
                return rank.fallbackPrefix() != null ? rank.fallbackPrefix() : "";
            }
            if (trimmed.startsWith(":") && trimmed.endsWith(":") && !rpHook.hasIcon(trimmed)) {
                return rank.fallbackPrefix() != null ? rank.fallbackPrefix() : "";
            }
            return prefix;
        }
        return rank.fallbackPrefix() != null ? rank.fallbackPrefix() : "";
    }

    private String formatTeamName(LobbyConfig.RankEntry rank) {
        int clampedWeight = Math.max(0, Math.min(999, rank.weight()));
        String raw = String.format("%03d_%s", clampedWeight, rank.id());
        return raw.length() > 16 ? raw.substring(0, 16) : raw;
    }

    private Component joinLines(Player player, List<String> lines, boolean isHeader) {
        if (lines == null || lines.isEmpty()) {
            return Component.empty();
        }
        List<Component> components = new ArrayList<>(lines.size());
        for (String line : lines) {
            if (isHeader && line != null && line.trim().startsWith(":") && line.trim().endsWith(":")) {
                components.add(renderer.renderLogoOrFallback(player, line, config.getScoreboardFallbackTitle()));
            } else {
                components.add(renderer.render(player, line));
            }
        }
        return Component.join(JoinConfiguration.newlines(), components);
    }
}
