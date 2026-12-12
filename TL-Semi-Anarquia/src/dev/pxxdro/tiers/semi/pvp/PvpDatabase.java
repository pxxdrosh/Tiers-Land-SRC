package dev.pxxdro.tiers.semi.pvp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class PvpDatabase implements AutoCloseable {
    private final Connection connection;

    PvpDatabase(Path path) throws IOException, SQLException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException error) {
            throw new SQLException("Driver SQLite ausente no JAR.", error);
        }
        connection = DriverManager.getConnection("jdbc:sqlite:" + path.toAbsolutePath());
        try (var statements = connection.createStatement()) {
            statements.execute("PRAGMA busy_timeout=500");
            statements.execute("PRAGMA journal_mode=WAL");
            statements.execute("PRAGMA synchronous=FULL");
            statements.execute("""
                    CREATE TABLE IF NOT EXISTS players (
                        uuid TEXT PRIMARY KEY, name TEXT NOT NULL, elo INTEGER NOT NULL, credits INTEGER NOT NULL,
                        kills INTEGER NOT NULL, baseline_kills INTEGER NOT NULL, deaths INTEGER NOT NULL,
                        streak INTEGER NOT NULL, best INTEGER NOT NULL, hunt_kills INTEGER NOT NULL, wanted INTEGER NOT NULL,
                        reputation INTEGER NOT NULL, trades INTEGER NOT NULL, betrayals INTEGER NOT NULL,
                        unranked_kills INTEGER NOT NULL DEFAULT 0
                    )
                    """);
            boolean hasUnrankedKills;
            try (var columns = statements.executeQuery("SELECT 1 FROM pragma_table_info('players') WHERE name = 'unranked_kills'")) {
                hasUnrankedKills = columns.next();
            }
            if (!hasUnrankedKills) statements.execute("ALTER TABLE players ADD COLUMN unranked_kills INTEGER NOT NULL DEFAULT 0");
            statements.execute("CREATE TABLE IF NOT EXISTS bounties (uuid TEXT PRIMARY KEY, amount INTEGER NOT NULL)");
            statements.execute("CREATE TABLE IF NOT EXISTS reward_locks (key TEXT PRIMARY KEY, expires INTEGER NOT NULL)");
            statements.execute("CREATE TABLE IF NOT EXISTS metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
            statements.execute("""
                    CREATE TABLE IF NOT EXISTS redeemed_crates (
                        crate_id TEXT PRIMARY KEY, player_id TEXT NOT NULL, credits INTEGER NOT NULL, redeemed_at INTEGER NOT NULL
                    )
                    """);
        } catch (SQLException | RuntimeException error) {
            try {
                connection.close();
            } catch (SQLException closeFailure) {
                error.addSuppressed(closeFailure);
            }
            throw error;
        }
    }

    boolean initialized() throws SQLException {
        try (var statement = connection.prepareStatement("SELECT 1 FROM metadata WHERE key = 'legacy_migration'")) {
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    List<PlayerRow> players() throws SQLException {
        List<PlayerRow> players = new ArrayList<>();
        try (var query = connection.createStatement(); var rows = query.executeQuery("SELECT * FROM players")) {
            while (rows.next()) {
                players.add(new PlayerRow(UUID.fromString(rows.getString("uuid")), rows.getString("name"), rows.getInt("elo"),
                        rows.getLong("credits"), rows.getInt("kills"), rows.getInt("baseline_kills"), rows.getInt("deaths"),
                        rows.getInt("streak"), rows.getInt("best"), rows.getInt("hunt_kills"), rows.getLong("wanted"),
                        rows.getInt("reputation"), rows.getInt("trades"), rows.getInt("betrayals"), rows.getLong("unranked_kills")));
            }
        }
        return players;
    }

    Map<UUID, Long> bounties() throws SQLException {
        Map<UUID, Long> bounties = new HashMap<>();
        try (var query = connection.createStatement(); var rows = query.executeQuery("SELECT uuid, amount FROM bounties")) {
            while (rows.next()) bounties.put(UUID.fromString(rows.getString("uuid")), rows.getLong("amount"));
        }
        return bounties;
    }

    Map<String, Long> locks(long now) throws SQLException {
        Map<String, Long> result = new HashMap<>();
        try (var query = connection.prepareStatement("SELECT key, expires FROM reward_locks WHERE expires > ?")) {
            query.setLong(1, now);
            try (var rows = query.executeQuery()) {
                while (rows.next()) result.put(rows.getString("key"), rows.getLong("expires"));
            }
        }
        return result;
    }

    boolean redeemed(UUID crateId) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT 1 FROM redeemed_crates WHERE crate_id = ?")) {
            statement.setString(1, crateId.toString());
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    void save(Collection<PlayerRow> players, Map<UUID, Long> bounties, Map<String, Long> locks,
              boolean migration, Redemption redemption) throws SQLException {
        connection.setAutoCommit(false);
        try {
            updatePlayers(players);
            updateBounties(bounties);
            updateLocks(locks);
            if (redemption != null) {
                try (var insert = connection.prepareStatement("INSERT INTO redeemed_crates VALUES (?, ?, ?, ?)")) {
                    insert.setString(1, redemption.crate().toString());
                    insert.setString(2, redemption.player().toString());
                    insert.setLong(3, redemption.credits());
                    insert.setLong(4, Instant.now().getEpochSecond());
                    insert.executeUpdate();
                }
            }
            if (migration) {
                try (var statement = connection.createStatement()) {
                    statement.executeUpdate("INSERT INTO metadata(key, value) VALUES ('legacy_migration', 'complete')");
                }
            }
            connection.commit();
        } catch (SQLException | RuntimeException error) {
            try {
                connection.rollback();
            } catch (SQLException rollbackError) {
                error.addSuppressed(rollbackError);
            }
            throw error;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    private void updatePlayers(Collection<PlayerRow> players) throws SQLException {
        if (players.isEmpty()) return;
        try (var statement = connection.prepareStatement("""
                INSERT INTO players (uuid, name, elo, credits, kills, baseline_kills, deaths, streak, best, hunt_kills,
                                     wanted, reputation, trades, betrayals, unranked_kills)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(uuid) DO UPDATE SET name=excluded.name, elo=excluded.elo, credits=excluded.credits,
                    kills=excluded.kills, baseline_kills=excluded.baseline_kills, deaths=excluded.deaths, streak=excluded.streak,
                    best=excluded.best, hunt_kills=excluded.hunt_kills, wanted=excluded.wanted, reputation=excluded.reputation,
                    trades=excluded.trades, betrayals=excluded.betrayals, unranked_kills=excluded.unranked_kills
                """)) {
            for (PlayerRow p : players) {
                statement.setString(1, p.uuid().toString());
                statement.setString(2, p.name());
                statement.setInt(3, p.elo());
                statement.setLong(4, p.credits());
                statement.setInt(5, p.kills());
                statement.setInt(6, p.baselineKills());
                statement.setInt(7, p.deaths());
                statement.setInt(8, p.streak());
                statement.setInt(9, p.best());
                statement.setInt(10, p.huntKills());
                statement.setLong(11, p.wanted());
                statement.setInt(12, p.reputation());
                statement.setInt(13, p.trades());
                statement.setInt(14, p.betrayals());
                statement.setLong(15, p.unrankedKills());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private void updateBounties(Map<UUID, Long> bounties) throws SQLException {
        if (bounties.isEmpty()) return;
        try (var write = connection.prepareStatement("INSERT INTO bounties VALUES (?, ?) ON CONFLICT(uuid) DO UPDATE SET amount=excluded.amount");
             var delete = connection.prepareStatement("DELETE FROM bounties WHERE uuid=?")) {
            for (var entry : bounties.entrySet()) {
                if (entry.getValue() > 0) {
                    write.setString(1, entry.getKey().toString());
                    write.setLong(2, entry.getValue());
                    write.addBatch();
                } else {
                    delete.setString(1, entry.getKey().toString());
                    delete.addBatch();
                }
            }
            write.executeBatch();
            delete.executeBatch();
        }
    }

    private void updateLocks(Map<String, Long> locks) throws SQLException {
        try (var remove = connection.prepareStatement("DELETE FROM reward_locks WHERE expires<=?")) {
            remove.setLong(1, Instant.now().getEpochSecond());
            remove.executeUpdate();
        }
        if (locks.isEmpty()) return;
        try (var statement = connection.prepareStatement("INSERT INTO reward_locks VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET expires=excluded.expires")) {
            for (var entry : locks.entrySet()) {
                statement.setString(1, entry.getKey());
                statement.setLong(2, entry.getValue());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    @Override
    public void close() throws SQLException {
        connection.close();
    }

    record PlayerRow(UUID uuid, String name, int elo, long credits, int kills, int baselineKills, int deaths, int streak,
                     int best, int huntKills, long wanted, int reputation, int trades, int betrayals, long unrankedKills) {}

    record Redemption(UUID crate, UUID player, long credits) {}
}
