package dev.pxxdro.tiers.semi.pvp;

import dev.pxxdro.tiers.semi.storage.AtomicYaml;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.Statistic;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class PvpLedger implements AutoCloseable {
    public static final long MAX_CREDITS = 1_000_000_000L;

    private final Logger logger;
    private final PvpDatabase database;
    private final int initialElo;
    private final int factor;
    private final int killCredits;
    private final long cooldown;
    private final int minimumBounty;
    private final int wantedThreshold;
    private final int wantedCredits;
    private final int minimumRatedTrade;
    private final int tradeReputationCooldown;
    private final Map<Integer, Integer> milestones = new HashMap<>();
    private final Map<UUID, Fighter> fighters = new HashMap<>();
    private final Map<UUID, Long> bounties = new HashMap<>();
    private final Map<String, Long> rewardLocks = new HashMap<>();
    private final Set<UUID> changedPlayers = new HashSet<>();
    private final Set<UUID> changedBounties = new HashSet<>();
    private final Set<String> changedLocks = new HashSet<>();

    public PvpLedger(JavaPlugin plugin) throws IOException, InvalidConfigurationException, SQLException {
        this(plugin.getDataFolder().toPath().resolve("pvp-data.sqlite"), plugin.getDataFolder().toPath().resolve("pvp-data.yml"),
                plugin.getConfig(), plugin.getLogger());
    }

    PvpLedger(Path file, Path legacy, ConfigurationSection config, Logger logger) throws IOException, InvalidConfigurationException, SQLException {
        this.logger = logger;
        initialElo = Math.clamp(config.getInt("pvp.initial-elo", 1000), 100, 10_000);
        factor = Math.clamp(config.getInt("pvp.elo-k-factor", 32), 1, 100);
        killCredits = Math.clamp(config.getInt("pvp.kill-credits", 25), 0, 1_000_000);
        cooldown = Math.clamp(config.getLong("pvp.repeat-kill-cooldown-seconds", 600), 0, 604800);
        minimumBounty = Math.clamp(config.getInt("pvp.minimum-bounty", 50), 1, 1_000_000);
        wantedThreshold = Math.clamp(config.getInt("wanted.kill-threshold", 3), 1, 100);
        wantedCredits = Math.clamp(config.getInt("wanted.credits-per-kill", 75), 0, 100_000);
        minimumRatedTrade = Math.max(1, config.getInt("reputation.minimum-trade-value", 20));
        tradeReputationCooldown = Math.clamp(config.getInt("reputation.trade-pair-cooldown-seconds", 3600), 60, 604800);
        ConfigurationSection rewards = config.getConfigurationSection("pvp.streak-rewards");
        if (rewards != null) {
            for (String key : rewards.getKeys(false)) {
                int count = Integer.parseInt(key);
                int value = rewards.getInt(key);
                if (count > 0 && value > 0) milestones.put(count, value);
            }
        }
        database = new PvpDatabase(file);
        try {
            if (database.initialized()) {
                loadDatabase();
            } else {
                loadLegacy(legacy);
                changedPlayers.addAll(fighters.keySet());
                changedBounties.addAll(bounties.keySet());
                changedLocks.addAll(rewardLocks.keySet());
                persist(true, null);
            }
        } catch (IOException | InvalidConfigurationException | SQLException | RuntimeException error) {
            try {
                database.close();
            } catch (SQLException closeFailure) {
                error.addSuppressed(closeFailure);
            }
            throw error;
        }
    }

    public void remember(Player player) {
        Fighter fighter = fighter(player.getUniqueId());
        if (fighter.baselineKills < 0) {
            fighter.baselineKills = Math.max(0, player.getStatistic(Statistic.PLAYER_KILLS) - fighter.kills);
            changedPlayers.add(player.getUniqueId());
        }
        if (!player.getName().equals(fighter.name)) {
            fighter.name = player.getName();
            changedPlayers.add(player.getUniqueId());
        }
    }

    public long scoreboardKills(Player player) {
        remember(player);
        Fighter fighter = fighter(player.getUniqueId());
        return (long) fighter.baselineKills + fighter.kills + fighter.unrankedKills;
    }

    public Profile profile(UUID id) {
        Fighter f = fighter(id);
        return new Profile(id, f.name, f.elo, f.credits, f.kills, f.deaths, f.streak, f.best,
                bounty(id), f.wanted, f.reputation, f.trades, f.betrayals);
    }

    public Profile find(String name) {
        for (Map.Entry<UUID, Fighter> entry : fighters.entrySet()) {
            if (entry.getValue().name.equalsIgnoreCase(name)) return profile(entry.getKey());
        }
        return null;
    }

    public List<Profile> ranking(int limit) {
        return fighters.keySet().stream().map(this::profile).filter(f -> f.kills() > 0 || f.deaths() > 0)
                .sorted(Comparator.comparingInt(Profile::elo).reversed()
                        .thenComparing(Comparator.comparingInt(Profile::kills).reversed())
                        .thenComparing(Profile::name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Profile::id)).limit(limit).toList();
    }

    public List<Profile> bounties(int limit) {
        return fighters.keySet().stream().map(this::profile).filter(profile -> profile.bounty() > 0)
                .sorted(Comparator.comparingLong(Profile::bounty).reversed().thenComparing(Profile::id))
                .limit(limit).toList();
    }

    public List<Profile> wanted(int limit) {
        return fighters.keySet().stream().map(this::profile).filter(profile -> profile.wanted() > 0)
                .sorted(Comparator.comparingLong(Profile::wanted).reversed().thenComparing(Profile::id))
                .limit(limit).toList();
    }

    int killsUntilWanted(UUID id) {
        return Math.max(0, wantedThreshold - fighter(id).huntKills);
    }

    private long bounty(UUID id) {
        return bounties.getOrDefault(id, 0L) + fighter(id).wanted;
    }

    long credits(UUID id, long amount) {
        Fighter f = fighter(id);
        long before = f.credits;
        f.credits = Math.clamp(f.credits + Math.clamp(amount, -MAX_CREDITS, MAX_CREDITS), 0, MAX_CREDITS);
        if (before != f.credits) changedPlayers.add(id);
        return f.credits - before;
    }

    public OptionalLong award(UUID id, long amount) {
        long changed = credits(id, amount);
        if (save()) return OptionalLong.of(changed);
        credits(id, -changed);
        return OptionalLong.empty();
    }

    public CrateReward redeem(UUID crate, UUID player, long amount) {
        long changed = 0;
        try {
            if (database.redeemed(crate)) return new CrateReward(CrateStatus.ALREADY_OPENED, 0);
            changed = credits(player, amount);
            persist(false, new PvpDatabase.Redemption(crate, player, changed));
            return new CrateReward(CrateStatus.OPENED, changed);
        } catch (SQLException error) {
            credits(player, -changed);
            logger.log(Level.SEVERE, "Falha no resgate SQLite da caixa " + crate + ".", error);
            return new CrateReward(CrateStatus.UNAVAILABLE, 0);
        }
    }

    public String placeBounty(UUID sponsor, UUID target, long amount) {
        if (sponsor.equals(target)) return "Você não pode colocar uma recompensa em si mesmo.";
        if (amount < minimumBounty || amount > MAX_CREDITS) return "O valor mínimo é " + minimumBounty + " créditos.";
        long before = bounties.getOrDefault(target, 0L);
        if (amount > MAX_CREDITS - bounty(target)) return "A recompensa atingiria o limite de créditos.";
        if (fighter(sponsor).credits < amount) return "Seu saldo é insuficiente.";
        credits(sponsor, -amount);
        bounties.put(target, before + amount);
        changedBounties.add(target);
        if (!save()) {
            credits(sponsor, amount);
            if (before == 0) bounties.remove(target);
            else bounties.put(target, before);
            return "Não foi possível salvar a recompensa. Seu saldo foi preservado.";
        }
        return null;
    }

    public String transfer(UUID from, UUID to, long amount) {
        if (from.equals(to) || amount < 1 || amount > MAX_CREDITS) return "Escolha outro jogador e um valor válido.";
        if (fighter(from).credits < amount) return "Seu saldo é insuficiente.";
        if (amount > MAX_CREDITS - fighter(to).credits) return "O destinatário atingiria o limite de créditos.";
        credits(from, -amount);
        credits(to, amount);
        if (!save()) {
            credits(from, amount);
            credits(to, -amount);
            return "Não foi possível salvar a transferência. Os saldos foram preservados.";
        }
        return null;
    }

    public void recordTrade(UUID seller, UUID buyer, long amount, long now) {
        if (seller.equals(buyer) || amount < minimumRatedTrade) return;
        String pair = seller.compareTo(buyer) < 0 ? seller + "_" + buyer : buyer + "_" + seller;
        String lock = "trade_" + pair;
        if (rewardLocks.getOrDefault(lock, 0L) > now) return;
        rewardLocks.put(lock, now + tradeReputationCooldown);
        changedLocks.add(lock);
        for (UUID id : List.of(seller, buyer)) {
            Fighter f = fighter(id);
            f.trades++;
            f.reputation = Math.min(10000, f.reputation + 1);
            changedPlayers.add(id);
        }
    }

    public Elimination death(UUID victimId, UUID killerId, long now, boolean betrayal) {
        Fighter victim = fighter(victimId);
        victim.deaths++;
        victim.streak = 0;
        changedPlayers.add(victimId);
        if (killerId == null || killerId.equals(victimId)) return null;

        Fighter killer = fighter(killerId);
        changedPlayers.add(killerId);
        String pair = killerId + "_" + victimId;
        if (rewardLocks.getOrDefault(pair, 0L) > now) {
            killer.unrankedKills++;
            return Elimination.repeated();
        }
        if (cooldown > 0) {
            rewardLocks.put(pair, now + cooldown);
            changedLocks.add(pair);
        }

        int change = updateElo(killer.elo, victim.elo, factor);
        killer.elo += change;
        victim.elo -= change;
        killer.kills++;
        killer.streak++;
        killer.best = Math.max(killer.best, killer.streak);

        long fundedBounty = bounties.getOrDefault(victimId, 0L);
        boolean hunted = victim.wanted > 0;
        int milestone = milestones.getOrDefault(killer.streak, 0);
        long basic = credits(killerId, (long) killCredits + milestone);
        long wantedPaid = credits(killerId, victim.wanted);
        victim.wanted -= wantedPaid;
        if (hunted && victim.wanted == 0) victim.huntKills = 0;
        long fundedPaid = credits(killerId, fundedBounty);
        if (fundedPaid == fundedBounty) bounties.remove(victimId);
        else bounties.put(victimId, fundedBounty - fundedPaid);
        if (fundedPaid > 0) changedBounties.add(victimId);

        int reputationDelta = hunted ? 5 : -3;
        long previousWanted = killer.wanted;
        if (!hunted) {
            killer.huntKills = Math.min(wantedThreshold, killer.huntKills + 1);
            if (killer.huntKills >= wantedThreshold) {
                killer.wanted += Math.min(wantedCredits, MAX_CREDITS - bounty(killerId));
            }
        }
        if (betrayal) {
            reputationDelta -= 15;
            killer.betrayals++;
        }
        killer.reputation = Math.clamp(killer.reputation + reputationDelta, -10000, 10000);
        return new Elimination(true, change, killer.streak, milestone, fundedPaid + wantedPaid,
                basic + fundedPaid + wantedPaid, wantedPaid, killer.wanted - previousWanted, betrayal);
    }

    static int updateElo(int winner, int loser, int factor) {
        double expected = 1.0 / (1.0 + Math.pow(10.0, (loser - winner) / 400.0));
        int change = Math.max(1, (int) Math.round(factor * (1 - expected)));
        return Math.min(change, Math.min(loser - 100, 10_000 - winner));
    }

    public boolean save() {
        if (changedPlayers.isEmpty() && changedBounties.isEmpty() && changedLocks.isEmpty()) return true;
        try {
            persist(false, null);
            return true;
        } catch (SQLException error) {
            logger.log(Level.SEVERE, "Falha ao salvar o progresso PvP no SQLite.", error);
            return false;
        }
    }

    private void persist(boolean migration, PvpDatabase.Redemption redemption) throws SQLException {
        rewardLocks.values().removeIf(expiry -> expiry <= Instant.now().getEpochSecond());
        Map<UUID, Long> pendingBounties = new HashMap<>();
        for (UUID id : changedBounties) pendingBounties.put(id, bounties.getOrDefault(id, 0L));
        Map<String, Long> pendingLocks = new HashMap<>();
        for (String key : changedLocks) {
            Long expiry = rewardLocks.get(key);
            if (expiry != null) pendingLocks.put(key, expiry);
        }
        List<PvpDatabase.PlayerRow> players = changedPlayers.stream().map(id -> row(id, fighters.get(id))).toList();
        database.save(players, pendingBounties, pendingLocks, migration, redemption);
        changedPlayers.clear();
        changedBounties.clear();
        changedLocks.clear();
    }

    private PvpDatabase.PlayerRow row(UUID id, Fighter f) {
        return new PvpDatabase.PlayerRow(id, f.name, f.elo, f.credits, f.kills, f.baselineKills, f.deaths, f.streak,
                f.best, f.huntKills, f.wanted, f.reputation, f.trades, f.betrayals, f.unrankedKills);
    }

    private void loadDatabase() throws SQLException {
        for (PvpDatabase.PlayerRow row : database.players()) {
            Fighter f = fighter(row.uuid());
            f.name = row.name();
            f.elo = row.elo();
            f.credits = row.credits();
            f.kills = row.kills();
            f.unrankedKills = row.unrankedKills();
            f.baselineKills = row.baselineKills();
            f.deaths = row.deaths();
            f.streak = row.streak();
            f.best = row.best();
            f.huntKills = row.huntKills();
            f.wanted = row.wanted();
            f.reputation = row.reputation();
            f.trades = row.trades();
            f.betrayals = row.betrayals();
        }
        bounties.putAll(database.bounties());
        rewardLocks.putAll(database.locks(Instant.now().getEpochSecond()));
    }

    private void loadLegacy(Path file) throws IOException, InvalidConfigurationException {
        YamlConfiguration data = AtomicYaml.load(file);
        ConfigurationSection profiles = data.getConfigurationSection("players");
        if (profiles != null) {
            for (String key : profiles.getKeys(false)) {
                UUID uuid = UUID.fromString(key);
                Fighter f = fighter(uuid);
                f.name = profiles.getString(key + ".name", uuid.toString());
                f.elo = Math.clamp(profiles.getInt(key + ".elo", initialElo), 100, 10_000);
                f.credits = Math.clamp(profiles.getLong(key + ".credits"), 0, MAX_CREDITS);
                f.kills = Math.max(0, profiles.getInt(key + ".kills"));
                f.baselineKills = Math.max(-1, profiles.getInt(key + ".baseline-kills", -1));
                f.deaths = Math.max(0, profiles.getInt(key + ".deaths"));
                f.streak = Math.max(0, profiles.getInt(key + ".streak"));
                f.best = Math.max(f.streak, profiles.getInt(key + ".best"));
                f.huntKills = Math.clamp(profiles.getInt(key + ".hunt-kills"), 0, wantedThreshold);
                f.wanted = Math.clamp(profiles.getLong(key + ".wanted"), 0, MAX_CREDITS);
                f.reputation = Math.clamp(profiles.getInt(key + ".reputation"), -10000, 10000);
                f.trades = Math.max(0, profiles.getInt(key + ".rated-trades"));
                f.betrayals = Math.max(0, profiles.getInt(key + ".betrayals"));
            }
        }
        ConfigurationSection bountyData = data.getConfigurationSection("bounties");
        if (bountyData != null) {
            for (String id : bountyData.getKeys(false)) {
                UUID uuid = UUID.fromString(id);
                long amount = Math.clamp(bountyData.getLong(id), 0, MAX_CREDITS - fighter(uuid).wanted);
                if (amount > 0) bounties.put(uuid, amount);
            }
        }
        ConfigurationSection locks = data.getConfigurationSection("reward-locks");
        if (locks != null) {
            long now = Instant.now().getEpochSecond();
            for (String pair : locks.getKeys(false)) {
                long expiry = locks.getLong(pair);
                if (expiry > now) rewardLocks.put(pair, expiry);
            }
        }
    }

    @Override
    public void close() {
        save();
        try {
            database.close();
        } catch (SQLException error) {
            logger.log(Level.WARNING, "Falha ao fechar o SQLite de PvP.", error);
        }
    }

    private Fighter fighter(UUID id) {
        return fighters.computeIfAbsent(id, key -> new Fighter(key.toString(), initialElo));
    }

    private static final class Fighter {
        private String name;
        private int elo;
        private long credits;
        private int kills;
        private long unrankedKills;
        private int baselineKills = -1;
        private int deaths;
        private int streak;
        private int best;
        private int huntKills;
        private long wanted;
        private int reputation;
        private int trades;
        private int betrayals;

        private Fighter(String name, int elo) {
            this.name = name;
            this.elo = elo;
        }
    }

    public record Profile(UUID id, String name, int elo, long credits, int kills, int deaths,
                          int streak, int best, long bounty, long wanted, int reputation, int trades, int betrayals) {
        public String fame() {
            if (reputation <= -10 && betrayals > 0) return "Traidor";
            if (reputation <= -10) return "Assassino";
            if (trades >= 5 && reputation >= 5) return "Comerciante";
            if (reputation >= 15) return "Confiável";
            return "Neutro";
        }
    }

    public record Elimination(boolean ranked, int elo, int streak, int milestone, long bounty, long credits,
                              long wantedPaid, long wantedAdded, boolean betrayal) {
        private static Elimination repeated() {
            return new Elimination(false, 0, 0, 0, 0, 0, 0, 0, false);
        }
    }

    public enum CrateStatus { OPENED, ALREADY_OPENED, UNAVAILABLE }

    public record CrateReward(CrateStatus status, long credits) {}
}
