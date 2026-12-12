package dev.pxxdro.tiers.land.data;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class LobbyPlayerManager {

    public static final class PlayerData {
        private int level = 0;
        private int xp = 0;
        private int maxXp = 100;
        private long coins = 0;
        private String firstJoin = DatabaseManager.formatNow();
        private String rankColor = "";
        private String language = "PT";

        public int getLevel() { return level; }
        public void setLevel(int level) { this.level = Math.max(0, level); }

        public int getXp() { return xp; }
        public void setXp(int xp) { this.xp = Math.max(0, xp); }

        public int getMaxXp() { return maxXp; }
        public void setMaxXp(int maxXp) { this.maxXp = Math.max(1, maxXp); }

        public long getCoins() { return coins; }
        public void setCoins(long coins) { this.coins = Math.max(0, coins); }

        public String getFirstJoin() { return firstJoin; }
        public void setFirstJoin(String firstJoin) {
            this.firstJoin = (firstJoin != null && !firstJoin.isBlank()) ? firstJoin : DatabaseManager.formatNow();
        }

        public String getRankColor() { return rankColor; }
        public void setRankColor(String rankColor) {
            this.rankColor = rankColor != null ? rankColor.trim().toLowerCase() : "";
        }

        public String getLanguage() { return language; }
        public void setLanguage(String language) {
            this.language = "EN".equalsIgnoreCase(language) ? "EN" : "PT";
        }
        public boolean isEnglish() {
            return "EN".equalsIgnoreCase(language);
        }
    }

    private final JavaPlugin plugin;
    private final DatabaseManager database;
    private final File playersDir;
    private final Map<UUID, PlayerData> cache = new ConcurrentHashMap<>();

    public LobbyPlayerManager(JavaPlugin plugin, DatabaseManager database) {
        this.plugin = plugin;
        this.database = database;
        this.playersDir = new File(plugin.getDataFolder(), "players");
        if (!playersDir.exists()) {
            playersDir.mkdirs();
        }
    }

    public PlayerData get(UUID uuid) {
        return cache.computeIfAbsent(uuid, this::loadFromDisk);
    }

    public PlayerData get(Player player) {
        return get(player.getUniqueId());
    }

    public void loadAsync(Player player, Runnable onLoaded) {
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            PlayerData data = database.isAvailable() ? database.loadOrCreate(uuid, name) : null;
            if (data == null) {
                data = loadFromDisk(uuid);
            }
            cache.put(uuid, data);
            if (onLoaded != null) {
                Bukkit.getScheduler().runTask(plugin, onLoaded);
            }
        });
    }

    public void saveAsync(Player player) {
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        PlayerData data = cache.get(uuid);
        if (data == null) {
            return;
        }
        if (database.isAvailable()) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> database.save(uuid, name, data));
        } else {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> saveToDisk(uuid, data));
        }
    }

    public void unload(Player player) {
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        PlayerData data = cache.remove(uuid);
        if (data != null) {
            if (database.isAvailable()) {
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> database.save(uuid, name, data));
            } else {
                saveToDisk(uuid, data);
            }
        }
    }

    public void saveAll() {
        for (Map.Entry<UUID, PlayerData> entry : cache.entrySet()) {
            UUID uuid = entry.getKey();
            PlayerData data = entry.getValue();
            if (database.isAvailable()) {
                String name = Bukkit.getOfflinePlayer(uuid).getName();
                database.save(uuid, name != null ? name : uuid.toString(), data);
            } else {
                saveToDisk(uuid, data);
            }
        }
    }

    private PlayerData loadFromDisk(UUID uuid) {
        PlayerData data = new PlayerData();
        File file = new File(playersDir, uuid + ".yml");
        if (!file.exists()) {
            data.setFirstJoin(DatabaseManager.formatNow());
            saveToDisk(uuid, data);
            return data;
        }
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        data.setLevel(yml.getInt("level", 0));
        data.setXp(yml.getInt("xp", 0));
        data.setMaxXp(yml.getInt("max-xp", 100));
        data.setCoins(yml.getLong("coins", 0L));
        data.setFirstJoin(yml.getString("first-join", DatabaseManager.formatNow()));
        data.setRankColor(yml.getString("rank-color", ""));
        data.setLanguage(yml.getString("language", "PT"));
        return data;
    }

    private void saveToDisk(UUID uuid, PlayerData data) {
        File file = new File(playersDir, uuid + ".yml");
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("level", data.getLevel());
        yml.set("xp", data.getXp());
        yml.set("max-xp", data.getMaxXp());
        yml.set("coins", data.getCoins());
        yml.set("first-join", data.getFirstJoin());
        yml.set("rank-color", data.getRankColor());
        yml.set("language", data.getLanguage());
        try {
            yml.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Falha ao salvar dados de " + uuid + ": " + e.getMessage());
        }
    }
}
