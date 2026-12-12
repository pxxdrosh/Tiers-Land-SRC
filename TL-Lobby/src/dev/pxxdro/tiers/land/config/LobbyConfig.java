package dev.pxxdro.tiers.land.config;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class LobbyConfig {

    public enum ScoreboardMode {
        CUSTOM,
        RPENGINE
    }

    public record RankEntry(
            String id,
            int weight,
            String permission,
            String prefix,
            String fallbackPrefix,
            String nameColor
    ) {}

    private final JavaPlugin plugin;

    private String domain;
    private String region;
    private String versions;
    private String lobbyId;
    private int updateIntervalTicks;

    private boolean mysqlEnabled;
    private String mysqlHost;
    private int mysqlPort;
    private String mysqlDatabase;
    private String mysqlUsername;
    private String mysqlPassword;
    private String mysqlTable;

    private boolean hotbarEnabled;
    private boolean hotbarClearOnJoin;
    private String modesScreenIcon;
    private String modesFallbackTitle;
    private String smpServer;
    private String practiceServer;
    private String battleRoyaleServer;
    private String profileScreenIcon;
    private String profileFallbackTitle;
    private String cosmeticsScreenIcon;
    private String cosmeticsFallbackTitle;

    private boolean teleportOnJoin;
    private double voidY;
    private boolean protectWorld;
    private boolean disableHunger;
    private boolean disableDamage;
    private boolean disableMobs;
    private boolean disableWeather;
    private boolean alwaysDay;
    private long dayTime;
    private boolean slimePadEnabled;
    private double slimePadHorizontal;
    private double slimePadVertical;
    private Location spawnLocation;

    private boolean chatEnabled;
    private String chatFormat;

    private boolean bossBarEnabled;
    private int bossBarIntervalTicks;
    private String bossBarColor;
    private String bossBarOverlay;
    private float bossBarProgress;
    private List<String> bossBarFrames;

    private boolean welcomeTitleEnabled;
    private String welcomeTitleText;
    private String welcomeSubtitle;
    private String welcomePrimaryColor;
    private String welcomeSecondaryColor;
    private int welcomeFrameTicks;
    private int welcomeCycles;

    private int progressBarLength;
    private String progressBarSymbol;
    private String progressBarFilledColor;
    private String progressBarEmptyColor;

    private boolean scoreboardEnabled;
    private ScoreboardMode scoreboardMode;
    private String rpEngineScoreboardId;
    private String scoreboardTitle;
    private String scoreboardFallbackTitle;
    private List<String> scoreboardLines;

    private boolean tabEnabled;
    private List<String> tabHeader;
    private List<String> tabFooter;
    private List<RankEntry> ranks;

    private String messagePrefix;
    private String msgNoPermission;
    private String msgReloaded;
    private String msgSpawnSet;
    private String msgOnlyPlayers;
    private String msgGamemodeChanged;
    private String msgGamemodeChangedOther;
    private String msgGamemodeUsage;

    public LobbyConfig(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        plugin.saveDefaultConfig();
        plugin.reloadConfig();
        FileConfiguration cfg = plugin.getConfig();
        cfg.options().copyDefaults(true);
        plugin.saveConfig();

        this.domain = cfg.getString("general.domain", "tiersland.com");
        this.region = cfg.getString("general.region", "São Paulo");
        this.versions = cfg.getString("general.versions", "1.21.11+");
        this.lobbyId = cfg.getString("general.lobby-id", "L1");
        this.updateIntervalTicks = Math.max(1, cfg.getInt("general.update-interval-ticks", 20));

        this.mysqlEnabled = cfg.getBoolean("mysql.enabled", false);
        this.mysqlHost = cfg.getString("mysql.host", "127.0.0.1");
        this.mysqlPort = cfg.getInt("mysql.port", 3306);
        this.mysqlDatabase = cfg.getString("mysql.database", "tiersland");
        this.mysqlUsername = cfg.getString("mysql.username", "root");
        this.mysqlPassword = cfg.getString("mysql.password", "");
        this.mysqlTable = cfg.getString("mysql.table", "tl_lobby_players");

        this.hotbarEnabled = cfg.getBoolean("hotbar.enabled", true);
        this.hotbarClearOnJoin = cfg.getBoolean("hotbar.clear-on-join", true);
        this.modesScreenIcon = cfg.getString("menus.modes.screen-icon", ":last:menu_modos_bg:");
        this.modesFallbackTitle = cfg.getString("menus.modes.fallback-title", "&8Selecionar Modo");
        this.smpServer = cfg.getString("menus.modes.smp.server", "smp");
        this.practiceServer = cfg.getString("menus.modes.practice.server", "practice");
        this.battleRoyaleServer = cfg.getString("menus.modes.battle-royale.server", "battleroyale");
        this.profileScreenIcon = cfg.getString("menus.profile.screen-icon", ":last:menu_perfil_bg:");
        this.profileFallbackTitle = cfg.getString("menus.profile.fallback-title", "&8Perfil");
        this.cosmeticsScreenIcon = cfg.getString("menus.cosmetics.screen-icon", ":last:menu_cosmeticos_bg:");
        this.cosmeticsFallbackTitle = cfg.getString("menus.cosmetics.fallback-title", "&8Cosméticos");

        this.teleportOnJoin = cfg.getBoolean("lobby.teleport-on-join", true);
        this.voidY = cfg.getDouble("lobby.void-y", 0.0);
        this.protectWorld = cfg.getBoolean("lobby.protect-world", true);
        this.disableHunger = cfg.getBoolean("lobby.disable-hunger", true);
        this.disableDamage = cfg.getBoolean("lobby.disable-damage", true);
        this.disableMobs = cfg.getBoolean("lobby.disable-mobs", true);
        this.disableWeather = cfg.getBoolean("lobby.disable-weather", true);
        this.alwaysDay = cfg.getBoolean("lobby.always-day", true);
        this.dayTime = cfg.getLong("lobby.day-time", 6000L);
        this.slimePadEnabled = cfg.getBoolean("lobby.slime-pad.enabled", true);
        this.slimePadHorizontal = cfg.getDouble("lobby.slime-pad.horizontal", 1.8);
        this.slimePadVertical = cfg.getDouble("lobby.slime-pad.vertical", 0.9);
        this.spawnLocation = readSpawn(cfg);

        this.chatEnabled = cfg.getBoolean("chat.enabled", true);
        this.chatFormat = cfg.getString("chat.format", "%prefix%%name_color%%player%&f: %message%");

        this.bossBarEnabled = cfg.getBoolean("bossbar.enabled", true);
        this.bossBarIntervalTicks = Math.max(1, cfg.getInt("bossbar.interval-ticks", 4));
        this.bossBarColor = cfg.getString("bossbar.color", "PURPLE");
        this.bossBarOverlay = cfg.getString("bossbar.overlay", "PROGRESS");
        this.bossBarProgress = (float) Math.max(0.0, Math.min(1.0, cfg.getDouble("bossbar.progress", 1.0)));
        this.bossBarFrames = new ArrayList<>(cfg.getStringList("bossbar.frames"));

        this.welcomeTitleEnabled = cfg.getBoolean("welcome-title.enabled", true);
        this.welcomeTitleText = cfg.getString("welcome-title.text", "TIERSLAND");
        this.welcomeSubtitle = cfg.getString("welcome-title.subtitle", "&7Bem-vindo ao lobby, &d%player%&7!");
        this.welcomePrimaryColor = cfg.getString("welcome-title.primary-color", "#A855F7");
        this.welcomeSecondaryColor = cfg.getString("welcome-title.secondary-color", "#FFFFFF");
        this.welcomeFrameTicks = Math.max(1, cfg.getInt("welcome-title.frame-ticks", 2));
        this.welcomeCycles = Math.max(1, cfg.getInt("welcome-title.cycles", 2));

        this.progressBarLength = Math.max(1, cfg.getInt("progress-bar.length", 18));
        this.progressBarSymbol = cfg.getString("progress-bar.symbol", "▬");
        this.progressBarFilledColor = cfg.getString("progress-bar.filled-color", "&d");
        this.progressBarEmptyColor = cfg.getString("progress-bar.empty-color", "&8");

        this.scoreboardEnabled = cfg.getBoolean("scoreboard.enabled", true);
        String modeRaw = cfg.getString("scoreboard.mode", "CUSTOM").toUpperCase();
        this.scoreboardMode = "RPENGINE".equals(modeRaw) ? ScoreboardMode.RPENGINE : ScoreboardMode.CUSTOM;
        this.rpEngineScoreboardId = cfg.getString("scoreboard.rpengine-id", "last:lobby");
        this.scoreboardTitle = cfg.getString("scoreboard.title", ":last:logo:");
        this.scoreboardFallbackTitle = cfg.getString("scoreboard.fallback-title", "&#A855F7&lTIERSLAND");
        this.scoreboardLines = new ArrayList<>(cfg.getStringList("scoreboard.lines"));

        this.tabEnabled = cfg.getBoolean("tablist.enabled", true);
        this.tabHeader = new ArrayList<>(cfg.getStringList("tablist.header"));
        this.tabFooter = new ArrayList<>(cfg.getStringList("tablist.footer"));
        this.ranks = readRanks(cfg);

        this.messagePrefix = cfg.getString("messages.prefix", "&#FF55AA&lTLLobby &8» &7");
        this.msgNoPermission = cfg.getString("messages.no-permission", "&cVocê não tem permissão para isso.");
        this.msgReloaded = cfg.getString("messages.reloaded", "&aConfiguração recarregada com sucesso.");
        this.msgSpawnSet = cfg.getString("messages.spawn-set", "&aSpawn do lobby definido na sua posição atual.");
        this.msgOnlyPlayers = cfg.getString("messages.only-players", "&cEste comando só pode ser usado por jogadores.");
        this.msgGamemodeChanged = cfg.getString("messages.gamemode-changed", "&aModo de jogo alterado para &f%gamemode%&a.");
        this.msgGamemodeChangedOther = cfg.getString("messages.gamemode-changed-other", "&aModo de jogo de &f%player% &aalterado para &f%gamemode%&a.");
        this.msgGamemodeUsage = cfg.getString("messages.gamemode-usage", "&cUso: /gamemode <0|1|2|3|survival|creative|adventure|spectator> [jogador]");
    }

    public void setSpawnLocation(Location loc) {
        if (loc == null || loc.getWorld() == null) {
            return;
        }
        this.spawnLocation = loc.clone();
        FileConfiguration cfg = plugin.getConfig();
        cfg.set("lobby.spawn.world", loc.getWorld().getName());
        cfg.set("lobby.spawn.x", loc.getX());
        cfg.set("lobby.spawn.y", loc.getY());
        cfg.set("lobby.spawn.z", loc.getZ());
        cfg.set("lobby.spawn.yaw", loc.getYaw());
        cfg.set("lobby.spawn.pitch", loc.getPitch());
        plugin.saveConfig();
    }

    private Location readSpawn(FileConfiguration cfg) {
        String worldName = cfg.getString("lobby.spawn.world", "world");
        World world = Bukkit.getWorld(worldName);
        if (world == null && !Bukkit.getWorlds().isEmpty()) {
            world = Bukkit.getWorlds().get(0);
        }
        if (world == null) {
            return null;
        }
        double x = cfg.getDouble("lobby.spawn.x", 0.5);
        double y = cfg.getDouble("lobby.spawn.y", 65.0);
        double z = cfg.getDouble("lobby.spawn.z", 0.5);
        float yaw = (float) cfg.getDouble("lobby.spawn.yaw", 0.0);
        float pitch = (float) cfg.getDouble("lobby.spawn.pitch", 0.0);
        return new Location(world, x, y, z, yaw, pitch);
    }

    private List<RankEntry> readRanks(FileConfiguration cfg) {
        List<RankEntry> list = new ArrayList<>();
        ConfigurationSection section = cfg.getConfigurationSection("tablist.ranks");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                ConfigurationSection sub = section.getConfigurationSection(key);
                if (sub == null) {
                    continue;
                }
                list.add(new RankEntry(
                        key,
                        sub.getInt("weight", 999),
                        sub.getString("permission", ""),
                        sub.getString("prefix", ""),
                        sub.getString("fallback-prefix", ""),
                        sub.getString("name-color", "&7")
                ));
            }
        }
        list.sort(Comparator.comparingInt(RankEntry::weight));
        return list;
    }

    public String getDomain() { return domain; }
    public String getRegion() { return region; }
    public String getVersions() { return versions; }
    public String getLobbyId() { return lobbyId; }
    public int getUpdateIntervalTicks() { return updateIntervalTicks; }

    public boolean isMysqlEnabled() { return mysqlEnabled; }
    public String getMysqlHost() { return mysqlHost; }
    public int getMysqlPort() { return mysqlPort; }
    public String getMysqlDatabase() { return mysqlDatabase; }
    public String getMysqlUsername() { return mysqlUsername; }
    public String getMysqlPassword() { return mysqlPassword; }
    public String getMysqlTable() { return mysqlTable; }

    public boolean isHotbarEnabled() { return hotbarEnabled; }
    public boolean isHotbarClearOnJoin() { return hotbarClearOnJoin; }
    public String getModesScreenIcon() { return modesScreenIcon; }
    public String getModesFallbackTitle() { return modesFallbackTitle; }
    public String getSmpServer() { return smpServer; }
    public String getPracticeServer() { return practiceServer; }
    public String getBattleRoyaleServer() { return battleRoyaleServer; }
    public String getProfileScreenIcon() { return profileScreenIcon; }
    public String getProfileFallbackTitle() { return profileFallbackTitle; }
    public String getCosmeticsScreenIcon() { return cosmeticsScreenIcon; }
    public String getCosmeticsFallbackTitle() { return cosmeticsFallbackTitle; }
    public FileConfiguration raw() { return plugin.getConfig(); }

    public boolean isTeleportOnJoin() { return teleportOnJoin; }
    public double getVoidY() { return voidY; }
    public boolean isProtectWorld() { return protectWorld; }
    public boolean isDisableHunger() { return disableHunger; }
    public boolean isDisableDamage() { return disableDamage; }
    public boolean isDisableMobs() { return disableMobs; }
    public boolean isDisableWeather() { return disableWeather; }
    public boolean isAlwaysDay() { return alwaysDay; }
    public long getDayTime() { return dayTime; }
    public boolean isSlimePadEnabled() { return slimePadEnabled; }
    public double getSlimePadHorizontal() { return slimePadHorizontal; }
    public double getSlimePadVertical() { return slimePadVertical; }
    public Location getSpawnLocation() { return spawnLocation; }

    public boolean isChatEnabled() { return chatEnabled; }
    public String getChatFormat() { return chatFormat; }

    public boolean isBossBarEnabled() { return bossBarEnabled; }
    public int getBossBarIntervalTicks() { return bossBarIntervalTicks; }
    public String getBossBarColor() { return bossBarColor; }
    public String getBossBarOverlay() { return bossBarOverlay; }
    public float getBossBarProgress() { return bossBarProgress; }
    public List<String> getBossBarFrames() { return bossBarFrames; }

    public boolean isWelcomeTitleEnabled() { return welcomeTitleEnabled; }
    public String getWelcomeTitleText() { return welcomeTitleText; }
    public String getWelcomeSubtitle() { return welcomeSubtitle; }
    public String getWelcomePrimaryColor() { return welcomePrimaryColor; }
    public String getWelcomeSecondaryColor() { return welcomeSecondaryColor; }
    public int getWelcomeFrameTicks() { return welcomeFrameTicks; }
    public int getWelcomeCycles() { return welcomeCycles; }

    public int getProgressBarLength() { return progressBarLength; }
    public String getProgressBarSymbol() { return progressBarSymbol; }
    public String getProgressBarFilledColor() { return progressBarFilledColor; }
    public String getProgressBarEmptyColor() { return progressBarEmptyColor; }

    public boolean isScoreboardEnabled() { return scoreboardEnabled; }
    public ScoreboardMode getScoreboardMode() { return scoreboardMode; }
    public String getRpEngineScoreboardId() { return rpEngineScoreboardId; }
    public String getScoreboardTitle() { return scoreboardTitle; }
    public String getScoreboardFallbackTitle() { return scoreboardFallbackTitle; }
    public List<String> getScoreboardLines() { return scoreboardLines; }

    public boolean isTabEnabled() { return tabEnabled; }
    public List<String> getTabHeader() { return tabHeader; }
    public List<String> getTabFooter() { return tabFooter; }
    public List<RankEntry> getRanks() { return ranks; }

    public String getMessagePrefix() { return messagePrefix; }
    public String getMsgNoPermission() { return msgNoPermission; }
    public String getMsgReloaded() { return msgReloaded; }
    public String getMsgSpawnSet() { return msgSpawnSet; }
    public String getMsgOnlyPlayers() { return msgOnlyPlayers; }
    public String getMsgGamemodeChanged() { return msgGamemodeChanged; }
    public String getMsgGamemodeChangedOther() { return msgGamemodeChangedOther; }
    public String getMsgGamemodeUsage() { return msgGamemodeUsage; }
}
