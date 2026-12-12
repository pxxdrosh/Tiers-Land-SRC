package dev.pxxdro.tiers.land.board;

import dev.pxxdro.tiers.land.config.LobbyConfig;
import dev.pxxdro.tiers.land.rp.RPEngineHook;
import dev.pxxdro.tiers.land.rp.TextRenderer;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ScoreboardManager {

    private static final String OBJECTIVE_NAME = "TLLobby";
    private static final int MAX_LINES = 15;

    private final LobbyConfig config;
    private final RPEngineHook rpHook;
    private final TextRenderer renderer;
    private final Map<UUID, Scoreboard> playerBoards = new ConcurrentHashMap<>();

    public ScoreboardManager(LobbyConfig config, RPEngineHook rpHook, TextRenderer renderer) {
        this.config = config;
        this.rpHook = rpHook;
        this.renderer = renderer;
    }

    public Scoreboard getOrCreateBoard(Player player) {
        return playerBoards.computeIfAbsent(player.getUniqueId(), uuid -> {
            Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
            player.setScoreboard(board);
            return board;
        });
    }

    public void update(Player player) {
        if (!config.isScoreboardEnabled()) {
            removeSidebar(player);
            return;
        }

        if (config.getScoreboardMode() == LobbyConfig.ScoreboardMode.RPENGINE && rpHook.isAvailable()) {
            rpHook.showScoreboard(player, config.getRpEngineScoreboardId());
            return;
        }

        Scoreboard board = getOrCreateBoard(player);
        if (player.getScoreboard() != board) {
            player.setScoreboard(board);
        }

        Component title = renderer.renderLogoOrFallback(
                player,
                config.getScoreboardTitle(),
                config.getScoreboardFallbackTitle()
        );

        Objective obj = board.getObjective(OBJECTIVE_NAME);
        if (obj == null) {
            obj = board.registerNewObjective(OBJECTIVE_NAME, Criteria.DUMMY, title);
            obj.setDisplaySlot(DisplaySlot.SIDEBAR);
            obj.numberFormat(NumberFormat.blank());
        } else {
            obj.displayName(title);
            if (obj.getDisplaySlot() != DisplaySlot.SIDEBAR) {
                obj.setDisplaySlot(DisplaySlot.SIDEBAR);
            }
            obj.numberFormat(NumberFormat.blank());
        }

        List<String> lines = config.getScoreboardLines();
        int count = Math.min(lines.size(), MAX_LINES);

        for (int i = 0; i < count; i++) {
            String raw = lines.get(i);
            String entryKey = "dl_" + i;
            Score score = obj.getScore(entryKey);
            score.setScore(count - i);

            if (isSpacerLine(raw)) {
                score.customName(Component.empty());
            } else {
                score.customName(renderer.render(player, raw));
            }
        }

        for (int i = count; i < MAX_LINES; i++) {
            board.resetScores("dl_" + i);
        }
    }

    public void remove(Player player) {
        playerBoards.remove(player.getUniqueId());
        if (config.getScoreboardMode() == LobbyConfig.ScoreboardMode.RPENGINE && rpHook.isAvailable()) {
            rpHook.resetScoreboard(player);
        }
    }

    private void removeSidebar(Player player) {
        Scoreboard board = playerBoards.get(player.getUniqueId());
        if (board != null) {
            Objective obj = board.getObjective(OBJECTIVE_NAME);
            if (obj != null) {
                obj.unregister();
            }
        }
    }

    private boolean isSpacerLine(String raw) {
        if (raw == null || raw.isBlank()) {
            return true;
        }
        String trimmed = raw.trim();
        return trimmed.length() == 2 && trimmed.charAt(0) == '&';
    }
}
