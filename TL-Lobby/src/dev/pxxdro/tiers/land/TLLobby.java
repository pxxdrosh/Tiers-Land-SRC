package dev.pxxdro.tiers.land;

import dev.pxxdro.tiers.land.board.ScoreboardManager;
import dev.pxxdro.tiers.land.command.LobbyCommand;
import dev.pxxdro.tiers.land.config.LobbyConfig;
import dev.pxxdro.tiers.land.data.DatabaseManager;
import dev.pxxdro.tiers.land.data.LobbyPlayerManager;
import dev.pxxdro.tiers.land.listener.LobbyListener;
import dev.pxxdro.tiers.land.menu.LobbyMenuManager;
import dev.pxxdro.tiers.land.rp.RPEngineHook;
import dev.pxxdro.tiers.land.rp.TextRenderer;
import dev.pxxdro.tiers.land.tab.TabManager;
import dev.pxxdro.tiers.land.ui.WelcomeAndBarManager;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public final class TLLobby extends JavaPlugin {

    private LobbyConfig lobbyConfig;
    private RPEngineHook rpHook;
    private DatabaseManager databaseManager;
    private LobbyPlayerManager playerManager;
    private TextRenderer textRenderer;
    private ScoreboardManager scoreboardManager;
    private TabManager tabManager;
    private WelcomeAndBarManager welcomeAndBarManager;
    private LobbyMenuManager menuManager;
    private BukkitTask updateTask;

    @Override
    public void onEnable() {
        this.lobbyConfig = new LobbyConfig(this);
        this.lobbyConfig.reload();

        this.rpHook = new RPEngineHook();
        this.rpHook.init();

        this.databaseManager = new DatabaseManager(this, lobbyConfig);
        this.databaseManager.init();

        this.playerManager = new LobbyPlayerManager(this, databaseManager);
        this.textRenderer = new TextRenderer(lobbyConfig, rpHook, playerManager);
        this.scoreboardManager = new ScoreboardManager(lobbyConfig, rpHook, textRenderer);
        this.tabManager = new TabManager(lobbyConfig, rpHook, playerManager, textRenderer, scoreboardManager);
        this.textRenderer.setTabManager(tabManager);
        this.welcomeAndBarManager = new WelcomeAndBarManager(this, lobbyConfig, textRenderer);
        this.menuManager = new LobbyMenuManager(this, lobbyConfig, rpHook, playerManager, tabManager, scoreboardManager);

        Bukkit.getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");
        Bukkit.getPluginManager().registerEvents(
                new LobbyListener(lobbyConfig, rpHook, playerManager, scoreboardManager, tabManager, welcomeAndBarManager, menuManager),
                this
        );

        LobbyCommand cmd = new LobbyCommand(this, lobbyConfig, rpHook, playerManager);
        registerCommand("TLLobby", cmd);
        registerCommand("setspawn", cmd);
        registerCommand("spawn", cmd);
        registerCommand("gamemode", cmd);

        applyWorldRules();
        welcomeAndBarManager.start();
        startUpdateTask();

        for (Player player : Bukkit.getOnlinePlayers()) {
            refreshPlayer(player);
        }

        getLogger().info("TLLobby habilitado! RPEngine: " + (rpHook.isAvailable() ? "conectado" : "modo fallback"));
    }

    @Override
    public void onDisable() {
        if (welcomeAndBarManager != null) {
            welcomeAndBarManager.stop();
        }
        if (updateTask != null) {
            updateTask.cancel();
            updateTask = null;
        }
        if (playerManager != null) {
            playerManager.saveAll();
        }
    }

    public void reloadPlugin() {
        lobbyConfig.reload();
        rpHook.init();
        databaseManager.init();
        applyWorldRules();
        welcomeAndBarManager.start();
        startUpdateTask();
        for (Player player : Bukkit.getOnlinePlayers()) {
            refreshPlayer(player);
        }
    }

    public void refreshPlayer(Player player) {
        scoreboardManager.update(player);
        tabManager.update(player);
    }

    private void applyWorldRules() {
        for (World world : Bukkit.getWorlds()) {
            if (lobbyConfig.isAlwaysDay()) {
                world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
                world.setTime(lobbyConfig.getDayTime());
            }
            if (lobbyConfig.isDisableWeather()) {
                world.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
                world.setStorm(false);
                world.setThundering(false);
            }
        }
    }

    private void startUpdateTask() {
        if (updateTask != null) {
            updateTask.cancel();
        }
        long interval = lobbyConfig.getUpdateIntervalTicks();
        this.updateTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                refreshPlayer(player);
            }
        }, interval, interval);
    }

    private void registerCommand(String name, LobbyCommand executor) {
        PluginCommand cmd = getCommand(name);
        if (cmd != null) {
            cmd.setExecutor(executor);
            cmd.setTabCompleter(executor);
        }
    }
}
