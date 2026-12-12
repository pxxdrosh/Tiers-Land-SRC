package dev.pxxdro.tiers.semi.pvp;

import dev.pxxdro.tiers.semi.guild.Guilds;
import dev.pxxdro.tiers.semi.rp.BedrockClients;
import dev.pxxdro.tiers.semi.rp.PackText;
import dev.pxxdro.tiers.semi.survival.DeathReturns;
import dev.pxxdro.tiers.semi.survival.SurvivalNpcs;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionEffectTypeCategory;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public final class Combat implements Listener {
    private final JavaPlugin plugin;
    private final BedrockClients clients;
    private final PackText text;
    private final PvpLedger ledger;
    private final Guilds guilds;
    private final long durationNanos;
    private final int logoutLoss;
    private final boolean deathCoordinates;
    private final boolean dropHeads;
    private final double spawnRadiusSquared;
    private final String spawnWorld;
    private final Set<String> blockedCommands;
    private final Map<UUID, Tag> tags = new HashMap<>();
    private final Map<UUID, UUID> logouts = new HashMap<>();

    public Combat(JavaPlugin plugin, PackText text, PvpLedger ledger, Guilds guilds, BedrockClients clients) {
        this.plugin = plugin;
        this.clients = clients;
        ConfigurationSection config = plugin.getConfig();
        this.text = text;
        this.ledger = ledger;
        this.guilds = guilds;
        durationNanos = TimeUnit.SECONDS.toNanos(Math.clamp(config.getInt("combat.duration-seconds", 25), 1, 300));
        logoutLoss = Math.max(0, config.getInt("combat.logout-loss-credits", 50));
        deathCoordinates = config.getBoolean("pvp.death-coordinates", true);
        dropHeads = config.getBoolean("pvp.drop-player-heads", true);
        int radius = Math.max(0, config.getInt("combat.safe-spawn-radius", 24));
        spawnRadiusSquared = (double) radius * radius;
        spawnWorld = config.getString("combat.safe-spawn-world", "world");
        blockedCommands = config.getStringList("combat.blocked-commands").stream()
                .map(Combat::commandName).collect(Collectors.toUnmodifiableSet());
    }

    public boolean isTagged(Player player) {
        return secondsLeft(player) > 0;
    }

    public long secondsLeft(Player player) {
        Tag tag = tags.get(player.getUniqueId());
        if (tag == null) return 0;
        return Math.max(0, TimeUnit.NANOSECONDS.toSeconds(tag.expiresAt() - System.nanoTime() + 999_999_999));
    }

    public boolean protectedSpawn(Location location) {
        if (spawnRadiusSquared == 0 || !location.getWorld().getName().equals(spawnWorld)) return false;
        Location center = location.getWorld().getSpawnLocation();
        double dx = location.getX() - center.getX();
        double dz = location.getZ() - center.getZ();
        return dx * dx + dz * dz <= spawnRadiusSquared;
    }

    public void tick() {
        var iterator = tags.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Tag> entry = iterator.next();
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null) {
                iterator.remove();
                continue;
            }
            long seconds = secondsLeft(player);
            if (seconds == 0) {
                iterator.remove();
                player.sendActionBar(text.legacy("&aVocê saiu de combate."));
                continue;
            }
            player.sendActionBar(text.legacy("&c⚔ Em combate &8· &f" + seconds + "s"));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        ledger.remember(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectSpawn(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player victim && attacker(event) instanceof Player attacker
                && !victim.equals(attacker) && protectedFrom(attacker, victim)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAllyFire(EntityCombustByEntityEvent event) {
        Entity source = event.getCombuster();
        if (source instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) source = shooter;
        if (source instanceof Player attacker && event.getEntity() instanceof Player victim
                && !victim.equals(attacker) && protectedFrom(attacker, victim)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSplash(PotionSplashEvent event) {
        if (!(event.getPotion().getShooter() instanceof Player attacker) || event.getPotion().getEffects().stream()
                .noneMatch(effect -> effect.getType().getCategory() == PotionEffectTypeCategory.HARMFUL)) return;
        for (var entity : event.getAffectedEntities()) {
            if (entity instanceof Player victim && !victim.equals(attacker) && protectedFrom(attacker, victim)) {
                event.setIntensity(entity, 0);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLingering(AreaEffectCloudApplyEvent event) {
        var cloud = event.getEntity();
        if (!(cloud.getSource() instanceof Player attacker)) return;
        boolean harmful = cloud.getCustomEffects().stream().anyMatch(effect -> effect.getType().getCategory() == PotionEffectTypeCategory.HARMFUL)
                || (cloud.getBasePotionType() != null && cloud.getBasePotionType().getPotionEffects().stream()
                .anyMatch(effect -> effect.getType().getCategory() == PotionEffectTypeCategory.HARMFUL));
        if (harmful) event.getAffectedEntities().removeIf(entity -> entity instanceof Player victim
                && !victim.equals(attacker) && protectedFrom(attacker, victim));
    }

    private boolean protectedFrom(Player attacker, Player victim) {
        return guilds.friendly(attacker.getUniqueId(), victim.getUniqueId())
                || protectedSpawn(victim.getLocation()) || protectedSpawn(attacker.getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (event.getFinalDamage() <= 0 || !(event.getEntity() instanceof Player victim)
                || !(attacker(event) instanceof Player attacker) || victim.equals(attacker)) return;
        if (!canFight(victim) || !canFight(attacker)) return;
        tag(attacker, victim);
        tag(victim, attacker);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!isTagged(event.getPlayer())) return;
        String raw = event.getMessage().split("\\s+", 2)[0];
        if (!blockedCommands.contains(commandName(raw))) return;
        event.setCancelled(true);
        event.getPlayer().sendMessage(text.legacy("&cEsse comando está bloqueado durante o combate."));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!isTagged(event.getPlayer())) return;
        boolean escape = switch (event.getCause()) {
            case COMMAND, PLUGIN, NETHER_PORTAL, END_PORTAL, END_GATEWAY -> true;
            default -> false;
        };
        if (escape || (event.getTo() != null && protectedSpawn(event.getTo()))) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(text.legacy("&cTeleporte bloqueado durante o combate."));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (isTagged(event.getPlayer()) && event.hasChangedBlock() && protectedSpawn(event.getTo())
                && !protectedSpawn(event.getFrom())) {
            event.setCancelled(true);
            event.getPlayer().sendActionBar(text.legacy("&cEspere o combate terminar para entrar no spawn."));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        UUID forced = logouts.remove(victim.getUniqueId());
        Player killer = deathKiller(event);
        PvpLedger.Elimination elimination = finishDeath(victim, forced != null ? forced : (killer != null ? killer.getUniqueId() : null));
        if (forced == null) DeathReturns.announce(plugin, event, killer, text, clients);
        else event.deathMessage(null);
        if (dropHeads && elimination != null && elimination.ranked()) {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            head.editMeta(SkullMeta.class, meta -> {
                meta.setPlayerProfile(victim.getPlayerProfile());
                meta.displayName(text.legacy("&cCabeça de " + victim.getName()));
            });
            event.getDrops().add(head);
        }
        if (deathCoordinates && forced == null) {
            Location at = victim.getLocation();
            victim.sendMessage(text.legacy("&8[&cPvP&8] &7Local da morte: &f" + at.getWorld().getName() + " "
                    + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ()));
        }
    }

    private static Player deathKiller(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        if (!canFight(victim)) return null;
        Entity cause = event.getDamageSource().getCausingEntity();
        if (SurvivalNpcs.isNpc(cause)) return null;
        Player killer = cause instanceof Player player ? player : victim.getKiller();
        return killer != null && !killer.getUniqueId().equals(victim.getUniqueId()) && canFight(killer) ? killer : null;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        boolean tagged = isTagged(player);
        Tag tag = tags.remove(player.getUniqueId());
        if (!tagged || player.isDead() || tag == null) return;
        long loss = -ledger.credits(player.getUniqueId(), -logoutLoss);
        logouts.put(player.getUniqueId(), tag.opponent());
        player.setHealth(0);
        UUID remaining = logouts.remove(player.getUniqueId());
        if (remaining != null) finishDeath(player, remaining);
        Bukkit.broadcast(text.legacy("&8[&cCombate&8] &f" + player.getName()
                + " &7saiu em combate e sofreu a penalidade de morte" + (loss > 0 ? " e &c" + loss + " créditos&7." : ".")));
        ledger.save();
    }

    private void tag(Player player, Player opponent) {
        if (!isTagged(player)) player.sendMessage(text.legacy("&cVocê entrou em combate. Sair agora terá penalidade."));
        tags.put(player.getUniqueId(), new Tag(opponent.getUniqueId(), System.nanoTime() + durationNanos));
    }

    private PvpLedger.Elimination finishDeath(Player player, UUID killerId) {
        tags.remove(player.getUniqueId());
        ledger.remember(player);
        if (killerId != null && guilds.friendly(killerId, player.getUniqueId())) killerId = null;
        long now = Instant.now().getEpochSecond();
        boolean betrayal = killerId != null && guilds.betrayal(killerId, player.getUniqueId(), now);
        PvpLedger.Elimination kill = ledger.death(player.getUniqueId(), killerId, now, betrayal);
        if (kill == null) return null;
        boolean saved = ledger.save();
        Player killer = Bukkit.getPlayer(killerId);
        if (killer == null) return kill;
        if (!kill.ranked()) {
            killer.sendMessage(text.legacy("&7Kill registrada na scoreboard. O intervalo de recompensas e de Procurados ainda está ativo para essa vítima."));
            return kill;
        }
        if (!saved) killer.sendMessage(text.legacy("&eO saldo da eliminação está pendente de gravação no SQLite."));
        killer.sendMessage(text.legacy("&8[&cPvP&8] &a+" + kill.elo() + " Elo &8· &6+" + kill.credits()
                + " créditos &8· &dSequência " + kill.streak()));
        if (kill.bounty() > 0) Bukkit.broadcast(text.legacy("&8[&6Bounty&8] &f" + killer.getName()
                + " &7resgatou &6" + kill.bounty() + " créditos &7pela eliminação de &f" + player.getName() + "&7."));
        if (kill.milestone() > 0) Bukkit.broadcast(text.legacy("&8[&dSequência&8] &f" + killer.getName()
                + " &7chegou a &d" + kill.streak() + " eliminações &7sem morrer."));
        if (kill.wantedAdded() > 0) killer.sendMessage(text.legacy("&8[&cProcurado&8] &7Sua cabeça vale &6"
                + ledger.profile(killerId).wanted() + " créditos automáticos&7. Consulte /procurados."));
        if (betrayal) killer.sendMessage(text.legacy("&cSua reputação caiu por atacar logo após romper uma aliança."));
        return kill;
    }

    private static Entity attacker(EntityDamageByEntityEvent event) {
        Entity attacker = event.getDamageSource().getCausingEntity();
        if (attacker instanceof Player) return attacker;
        if (event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
            return shooter;
        }
        return event.getDamager();
    }

    private static boolean canFight(Player player) {
        return player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE;
    }

    private static String commandName(String value) {
        String name = value.toLowerCase(Locale.ROOT).replaceFirst("^/", "");
        return name.substring(name.lastIndexOf(':') + 1);
    }

    private record Tag(UUID opponent, long expiresAt) {}
}
