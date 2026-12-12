package dev.pxxdro.tiers.land.data;

import dev.pxxdro.tiers.land.config.LobbyConfig;
import org.bukkit.plugin.java.JavaPlugin;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

public final class DatabaseManager {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
            .withZone(ZoneId.of("America/Sao_Paulo"));

    private final JavaPlugin plugin;
    private final LobbyConfig config;
    private boolean available;

    public DatabaseManager(JavaPlugin plugin, LobbyConfig config) {
        this.plugin = plugin;
        this.config = config;
    }

    public void init() {
        this.available = false;
        if (!config.isMysqlEnabled()) {
            return;
        }
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException ignored) {
            try {
                Class.forName("com.mysql.jdbc.Driver");
            } catch (ClassNotFoundException e) {
                plugin.getLogger().warning("Driver MySQL não encontrado; usando armazenamento YAML local.");
                return;
            }
        }

        try (Connection conn = getConnection(); Statement st = conn.createStatement()) {
            String table = sanitizeTable(config.getMysqlTable());
            st.executeUpdate("CREATE TABLE IF NOT EXISTS `" + table + "` ("
                    + "`uuid` VARCHAR(36) NOT NULL PRIMARY KEY,"
                    + "`name` VARCHAR(16) NOT NULL,"
                    + "`level` INT NOT NULL DEFAULT 0,"
                    + "`xp` INT NOT NULL DEFAULT 0,"
                    + "`max_xp` INT NOT NULL DEFAULT 100,"
                    + "`coins` BIGINT NOT NULL DEFAULT 0,"
                    + "`rank_color` VARCHAR(32) NOT NULL DEFAULT '',"
                    + "`language` VARCHAR(8) NOT NULL DEFAULT 'PT',"
                    + "`first_join` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;");
            try {
                st.executeUpdate("ALTER TABLE `" + table + "` ADD COLUMN `rank_color` VARCHAR(32) NOT NULL DEFAULT ''");
            } catch (SQLException ignored) {
                // Column already exists
            }
            try {
                st.executeUpdate("ALTER TABLE `" + table + "` ADD COLUMN `language` VARCHAR(8) NOT NULL DEFAULT 'PT'");
            } catch (SQLException ignored) {
                // Column already exists
            }
            this.available = true;
            plugin.getLogger().info("Conectado ao MySQL com sucesso (tabela " + table + ").");
        } catch (SQLException e) {
            plugin.getLogger().warning("Falha ao conectar no MySQL (" + e.getMessage() + "); usando YAML local.");
            this.available = false;
        }
    }

    public boolean isAvailable() {
        return available;
    }

    public LobbyPlayerManager.PlayerData loadOrCreate(UUID uuid, String name) {
        if (!available) {
            return null;
        }
        String table = sanitizeTable(config.getMysqlTable());
        String selectSql = "SELECT level, xp, max_xp, coins, rank_color, language, first_join FROM `" + table + "` WHERE uuid = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(selectSql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    LobbyPlayerManager.PlayerData data = new LobbyPlayerManager.PlayerData();
                    data.setLevel(rs.getInt("level"));
                    data.setXp(rs.getInt("xp"));
                    data.setMaxXp(rs.getInt("max_xp"));
                    data.setCoins(rs.getLong("coins"));
                    data.setRankColor(rs.getString("rank_color"));
                    data.setLanguage(rs.getString("language"));
                    Timestamp ts = rs.getTimestamp("first_join");
                    data.setFirstJoin(ts != null ? DATE_FORMAT.format(ts.toInstant()) : formatNow());
                    return data;
                }
            }

            Timestamp now = Timestamp.from(Instant.now());
            String insertSql = "INSERT INTO `" + table + "` (uuid, name, level, xp, max_xp, coins, rank_color, language, first_join) VALUES (?, ?, 0, 0, 100, 0, '', 'PT', ?)";
            try (PreparedStatement ins = conn.prepareStatement(insertSql)) {
                ins.setString(1, uuid.toString());
                ins.setString(2, name);
                ins.setTimestamp(3, now);
                ins.executeUpdate();
            }
            LobbyPlayerManager.PlayerData data = new LobbyPlayerManager.PlayerData();
            data.setFirstJoin(DATE_FORMAT.format(now.toInstant()));
            return data;
        } catch (SQLException e) {
            plugin.getLogger().warning("Erro ao carregar jogador " + name + " do MySQL: " + e.getMessage());
            return null;
        }
    }

    public void save(UUID uuid, String name, LobbyPlayerManager.PlayerData data) {
        if (!available || data == null) {
            return;
        }
        String table = sanitizeTable(config.getMysqlTable());
        String sql = "UPDATE `" + table + "` SET name = ?, level = ?, xp = ?, max_xp = ?, coins = ?, rank_color = ?, language = ? WHERE uuid = ?";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setInt(2, data.getLevel());
            ps.setInt(3, data.getXp());
            ps.setInt(4, data.getMaxXp());
            ps.setLong(5, data.getCoins());
            ps.setString(6, data.getRankColor());
            ps.setString(7, data.getLanguage());
            ps.setString(8, uuid.toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().warning("Erro ao salvar jogador " + name + " no MySQL: " + e.getMessage());
        }
    }

    public static String formatNow() {
        return DATE_FORMAT.format(Instant.now());
    }

    private Connection getConnection() throws SQLException {
        String url = "jdbc:mysql://" + config.getMysqlHost() + ":" + config.getMysqlPort()
                + "/" + config.getMysqlDatabase()
                + "?useSSL=false&autoReconnect=true&allowPublicKeyRetrieval=true";
        return DriverManager.getConnection(url, config.getMysqlUsername(), config.getMysqlPassword());
    }

    private String sanitizeTable(String table) {
        if (table == null || table.isBlank()) {
            return "tl_lobby_players";
        }
        return table.replaceAll("[^a-zA-Z0-9_]", "");
    }
}
