package dev.pxxdro.tiers.semi.survival;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import dev.pxxdro.tiers.semi.display.NpcPlayerList;
import dev.pxxdro.tiers.semi.display.Tags;
import dev.pxxdro.tiers.semi.pvp.Combat;
import dev.pxxdro.tiers.semi.rp.PackText;
import dev.pxxdro.tiers.semi.teleport.SafeSurface;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import io.papermc.paper.event.entity.EntityPortalReadyEvent;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.stream.Collectors;

public final class SurvivalNpcs implements BasicCommand, Listener, AutoCloseable {
    private static final String OWNER = "pxxdrosh";
    private static final String NPC_MARKER = "tlsemi_npc";
    private final JavaPlugin plugin;
    private final PackText text;
    private final Combat combat;
    private final SafeSurface surface;
    private final String worldName;
    private final String memberNameStyle;
    private final String memberTabStyle;
    private final List<Bot> bots = new ArrayList<>();
    private final List<Bot> activeBots = new ArrayList<>();
    private final int maxBodies;
    private NpcPlayerList tab;
    private boolean tabUnavailable;
    private BukkitTask task;
    private UUID coordinator;
    private long ticks;
    private int actionCursor;
    private int spawnCursor;
    private volatile int listedNpcs;

    public SurvivalNpcs(JavaPlugin plugin, PackText text, Combat combat, SafeSurface surface, Tags tags) {
        this.plugin = plugin;
        this.text = text;
        this.combat = combat;
        this.surface = surface;
        Tags.Rank member = tags.member();
        memberNameStyle = tags.prefix(member) + member.nameColor();
        memberTabStyle = tags.textPrefix(member) + member.nameColor();
        var config = plugin.getConfig();
        worldName = config.getString("npcs.world", "world");
        maxBodies = Math.clamp(config.getInt("npcs.max-active", 12), 1, 40);
        int count = Math.clamp(config.getInt("npcs.count", 39), 30, 40);
        var names = new LinkedHashSet<String>();
        for (String name : config.getStringList("npcs.names")) {
            if (bots.size() == count) break;
            if (name.matches("[A-Za-z0-9_]{3,16}") && names.add(name.toLowerCase(Locale.ROOT))) bots.add(new Bot(name));
        }
    }

    @Override
    public boolean canUse(CommandSender sender) {
        return sender instanceof Player player && OWNER.equals(player.getName());
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        if (!canUse(source.getSender())) return;
        Player owner = (Player) source.getSender();
        if (args.length == 1 && args[0].equalsIgnoreCase("off")) {
            close();
            owner.sendMessage(text.legacy("&7NPCs desligados."));
            return;
        }
        if (args.length != 1 || !args[0].equalsIgnoreCase("on")) {
            owner.sendMessage(text.legacy("&7Use /xd on ou /xd off."));
            return;
        }
        if (task != null) {
            owner.sendMessage(text.legacy("&eNPCs já estão ativos."));
            return;
        }
        if (bots.isEmpty() || plugin.getServer().getWorld(worldName) == null) {
            owner.sendMessage(text.legacy("&cVerifique o mundo e os nicks configurados em npcs."));
            return;
        }
        coordinator = owner.getUniqueId();
        ticks = 0;
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 2);
        listedNpcs = bots.size();
        refreshTab();
        owner.sendMessage(text.legacy("&aNPCs ligados. Até &f" + Math.min(maxBodies, bots.size())
                + " &aficam ativos no mapa de " + worldName + " ao mesmo tempo."));
    }

    @Override
    public List<String> suggest(CommandSourceStack source, String[] args) {
        if (!canUse(source.getSender()) || args.length > 1) return List.of();
        String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        return List.of("on", "off").stream().filter(value -> value.startsWith(prefix)).toList();
    }

    public int displayedOnline(int players) {
        return players + listedNpcs;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPing(PaperServerListPingEvent event) {
        if (event.shouldHidePlayers()) return;
        int players = event.getNumPlayers();
        int total = displayedOnline(players);
        if (total != players) event.setNumPlayers(total);
        var motd = event.motd();
        var rendered = motd.replaceText(replacement -> replacement.matchLiteral("%online%").replacement(Integer.toString(total)));
        if (!rendered.equals(motd)) event.motd(rendered);
    }

    private void tick() {
        ticks += 2;
        if (ticks == 2 || ticks % 20 == 0) maintainBodies();
        int budget = Math.min(4, activeBots.size());
        for (int i = 0; i < budget; i++) {
            Bot bot = activeBots.get(actionCursor % activeBots.size());
            actionCursor = (actionCursor + 1) % activeBots.size();
            if (hasBody(bot)) act(bot);
        }
    }

    private void maintainBodies() {
        refreshTab();
        World world = plugin.getServer().getWorld(worldName);
        List<Player> players = world == null ? List.of() : world.getPlayers().stream().filter(SurvivalNpcs::canFight).toList();
        List<Location> positions = players.stream().map(Player::getLocation).toList();
        var occupied = plugin.getServer().getOnlinePlayers().stream()
                .map(player -> player.getName().toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        activeBots.clear();
        for (Bot bot : bots) {
            if (!hasBody(bot)) {
                bot.body = null;
                continue;
            }
            Location at = bot.body.getLocation();
            if (activeBots.size() >= maxBodies || occupied.contains(bot.name.toLowerCase(Locale.ROOT))
                    || !bot.canStayAt(at) || !tickingChunk(bot.chunk) || at.getWorld() != world
                    || positions.stream().noneMatch(pos -> pos.distanceSquared(at) <= 80 * 80)) {
                bot.remove();
            } else activeBots.add(bot);
        }
        if (players.isEmpty() || activeBots.size() >= maxBodies) return;
        for (int i = 0; i < bots.size(); i++) {
            Bot bot = bots.get(spawnCursor);
            spawnCursor = (spawnCursor + 1) % bots.size();
            if (bot.body != null || ticks < bot.readyAt || occupied.contains(bot.name.toLowerCase(Locale.ROOT))) continue;
            var random = ThreadLocalRandom.current();
            Player anchor = random.nextBoolean() ? plugin.getServer().getPlayer(coordinator) : null;
            if (anchor == null || anchor.getWorld() != world || !canFight(anchor)) anchor = players.get(random.nextInt(players.size()));
            if (spawn(bot, anchor)) activeBots.add(bot);
            break;
        }
    }

    private void refreshTab() {
        if (tabUnavailable || (tab == null && task == null)) return;
        try {
            if (tab == null) {
                tab = new NpcPlayerList(plugin.getServer().getClass().getClassLoader(),
                        name -> text.bedrock(memberTabStyle + name, false));
            }
            var players = List.copyOf(plugin.getServer().getOnlinePlayers());
            List<String> names = List.of();
            if (task != null) {
                var occupied = players.stream().map(player -> player.getName().toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
                names = bots.stream().map(bot -> bot.name).filter(name -> !occupied.contains(name.toLowerCase(Locale.ROOT))).toList();
                listedNpcs = names.size();
            }
            tab.update(players, names);
        } catch (ReflectiveOperationException | LinkageError error) {
            tabUnavailable = true;
            plugin.getLogger().log(Level.WARNING, "Não foi possível enviar as entradas dos NPCs para o TAB nesta versão do servidor.", error);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (tab != null) tab.forget(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleportCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (task == null || !player.hasPermission("minecraft.command.teleport")) return;
        String[] args = event.getMessage().strip().split("\\s+");
        if (args.length != 2 || !isTeleportLabel(args[0])) return;
        if (plugin.getServer().getPlayerExact(args[1]) != null) return;
        for (Bot bot : bots) {
            if (!bot.name.equalsIgnoreCase(args[1])) continue;
            event.setCancelled(true);
            if (bot.body == null || !bot.body.isValid() || bot.body.isDead()) {
                player.sendMessage(text.legacy("&e" + bot.name + " ainda não está no mapa."));
            } else if (player.teleport(bot.body, PlayerTeleportEvent.TeleportCause.COMMAND)) {
                player.sendMessage(text.legacy("&aTeleportado até &f" + bot.name + "&a."));
            }
            return;
        }
    }

    private static boolean isTeleportLabel(String label) {
        return switch (label.toLowerCase(Locale.ROOT)) {
            case "/tp", "/teleport", "/minecraft:tp", "/minecraft:teleport" -> true;
            default -> false;
        };
    }

    private static boolean hasBody(Bot bot) {
        return bot.body != null && bot.body.isValid() && !bot.body.isDead();
    }

    private boolean spawn(Bot bot, Player anchor) {
        Location origin = anchor.getLocation();
        World world = origin.getWorld();
        var random = ThreadLocalRandom.current();
        int originX = origin.getBlockX() >> 4;
        int originZ = origin.getBlockZ() >> 4;
        List<Chunk> nearby = new ArrayList<>();
        for (Chunk chunk : world.getLoadedChunks()) {
            if (Math.abs(chunk.getX() - originX) <= 3 && Math.abs(chunk.getZ() - originZ) <= 3) nearby.add(chunk);
        }
        if (nearby.isEmpty()) return false;
        for (int attempt = 0; attempt < 8; attempt++) {
            Chunk chunk = nearby.get(random.nextInt(nearby.size()));
            if (!tickingChunk(chunk)) continue;
            int x = (chunk.getX() << 4) + random.nextInt(3, 13);
            int z = (chunk.getZ() << 4) + random.nextInt(3, 13);
            Location safe = surface.loadedSurface(world, x, z);
            if (safe == null || Math.abs(safe.getY() - origin.getY()) > 30 || combat.protectedSpawn(safe)
                    || activeBots.stream().anyMatch(other -> hasBody(other) && other.body.getLocation().distanceSquared(safe) < 9)) continue;
            bot.chunk = chunk;
            bot.body = world.spawn(safe, Mannequin.class, entity -> {
                entity.addScoreboardTag(NPC_MARKER);
                entity.setPersistent(false);
                entity.setInvulnerable(false);
                entity.setCanPickupItems(false);
                entity.setImmovable(false);
                entity.setCollidable(false);
                entity.setPortalCooldown(Integer.MAX_VALUE);
                preventKnockback(entity, Attribute.KNOCKBACK_RESISTANCE);
                preventKnockback(entity, Attribute.EXPLOSION_KNOCKBACK_RESISTANCE);
                entity.setDescription(null);
                String skin = plugin.getConfig().getString("npcs.skins." + bot.name, "");
                if (skin.matches("[A-Za-z0-9_]{3,16}")) {
                    entity.setProfile(ResolvableProfile.resolvableProfile().name(skin).build());
                }
                entity.customName(text.render(memberNameStyle + bot.name));
                entity.setCustomNameVisible(true);
                entity.getEquipment().setItemInMainHand(new ItemStack(bot.weapon));
                if (bot.weapon == Material.IRON_SWORD) {
                    entity.getEquipment().setChestplate(new ItemStack(Material.CHAINMAIL_CHESTPLATE));
                }
            });
            bot.target = null;
            bot.turnAt = 0;
            bot.attackAt = 0;
            bot.healAt = 0;
            return bot.body.isValid();
        }
        return false;
    }

    private void act(Bot bot) {
        Mannequin body = bot.body;
        Location at = body.getLocation();
        if (!bot.canStayAt(at) || !bot.chunk.isLoaded()) {
            bot.remove();
            return;
        }
        var random = ThreadLocalRandom.current();
        if (bot.target != null && (!bot.target.isValid() || bot.target.isDead() || bot.target.getWorld() != at.getWorld()
                || bot.target.getLocation().distanceSquared(at) > 18 * 18 || combat.protectedSpawn(bot.target.getLocation())
                || (bot.target instanceof Player player && !canFight(player)))) bot.target = null;
        if (bot.target == null && ticks >= bot.turnAt) {
            bot.turnAt = ticks + random.nextLong(40, 130);
            bot.heading = random.nextFloat(360);
            if (random.nextInt(4) == 0 && !combat.protectedSpawn(at)) {
                for (Bot other : activeBots) {
                    if (other == bot || !hasBody(other)) continue;
                    Location otherAt = other.body.getLocation();
                    if (!bot.canStayAt(otherAt) || at.distanceSquared(otherAt) > 64 || combat.protectedSpawn(otherAt)) continue;
                    bot.target = other.body;
                    break;
                }
            }
        }
        boolean retreating = body.getHealth() <= 7 && bot.target != null;
        if (retreating && ticks >= bot.healAt) {
            bot.healAt = ticks + 180;
            body.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 65, 0));
        }
        float yaw = bot.heading;
        if (bot.target != null) {
            Location targetAt = bot.target.getLocation();
            yaw = at.clone().setDirection(targetAt.toVector().subtract(at.toVector())).getYaw();
            if (!retreating && targetAt.distanceSquared(at) <= 8 && bot.canStayAt(targetAt) && !combat.protectedSpawn(at)) {
                body.setRotation(yaw, 0);
                if (ticks < bot.attackAt) return;
                if (body.hasLineOfSight(bot.target)) {
                    bot.attackAt = ticks + random.nextLong(16, 26);
                    body.swingMainHand();
                    bot.target.damage(bot.weapon == Material.IRON_SWORD ? 5 : 4, body);
                    return;
                }
            }
        }
        move(bot, at, retreating ? yaw + 180 : yaw);
    }

    private void move(Bot bot, Location at, float yaw) {
        Mannequin body = bot.body;
        double radians = Math.toRadians(yaw);
        double dx = -Math.sin(radians);
        double dz = Math.cos(radians);
        Location next = at.clone().add(dx * 0.85, 0, dz * 0.85);
        if (!bot.canStayAt(next)) {
            var stopped = body.getVelocity().setX(0).setZ(0);
            body.setVelocity(stopped);
            bot.heading = yaw + 145;
            bot.turnAt = ticks + 16;
            return;
        }
        int step = surface.loadedStep(next);
        if (step == Integer.MIN_VALUE || combat.protectedSpawn(next)) {
            bot.heading = yaw + 95;
            bot.turnAt = ticks + 24;
            return;
        }
        body.setRotation(yaw, 0);
        double speed = bot.target != null ? 0.23 : 0.16;
        var velocity = body.getVelocity();
        velocity.setX(dx * speed).setZ(dz * speed);
        if (step > at.getBlockY() && body.isOnGround()) velocity.setY(0.42);
        body.setVelocity(velocity);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void blockPortal(EntityPortalReadyEvent event) {
        if (isNpc(event.getEntity())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void blockNpcTeleport(EntityTeleportEvent event) {
        if (isNpc(event.getEntity())) event.setCancelled(true);
    }

    private static void preventKnockback(Mannequin npc, Attribute attribute) {
        var value = npc.getAttribute(attribute);
        if (value != null) value.setBaseValue(1);
    }

    private static boolean tickingChunk(Chunk chunk) {
        return chunk.isLoaded() && chunk.getLoadLevel() == Chunk.LoadLevel.ENTITY_TICKING;
    }

    private static boolean insideChunk(int x, int z) {
        int localX = x & 15;
        int localZ = z & 15;
        return localX >= 3 && localX <= 12 && localZ >= 3 && localZ <= 12;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectSpawn(EntityDamageByEntityEvent event) {
        Entity source = event.getDamageSource().getCausingEntity();
        if (source != null && (managed(event.getEntity()) != null || managed(source) != null)
                && (combat.protectedSpawn(event.getEntity().getLocation()) || combat.protectedSpawn(source.getLocation()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void retaliate(EntityDamageByEntityEvent event) {
        Bot bot = managed(event.getEntity());
        Entity source = event.getDamageSource().getCausingEntity();
        if (bot == null || event.getFinalDamage() <= 0) return;
        if (source instanceof Player player && canFight(player)) bot.target = player;
        else if (source instanceof Mannequin other && managed(other) != null) bot.target = other;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent event) {
        Bot bot = managed(event.getEntity());
        if (bot == null) return;
        event.getDrops().clear();
        event.setDroppedExp(0);
        bot.readyAt = ticks + ThreadLocalRandom.current().nextLong(160, 320);
    }

    private Bot managed(Entity entity) {
        if (task == null || !isNpc(entity)) return null;
        for (Bot bot : bots) {
            if (entity.equals(bot.body)) return bot;
        }
        return null;
    }

    public static boolean isNpc(Entity entity) {
        return entity instanceof Mannequin && entity.getScoreboardTags().contains(NPC_MARKER);
    }

    private static boolean canFight(Player player) {
        return !player.isDead() && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE);
    }

    @Override
    public void close() {
        listedNpcs = 0;
        if (task != null) task.cancel();
        task = null;
        refreshTab();
        activeBots.clear();
        actionCursor = 0;
        spawnCursor = 0;
        coordinator = null;
        bots.forEach(bot -> {
            bot.remove();
            bot.readyAt = 0;
        });
    }

    private static final class Bot {
        private final String name;
        private final Material weapon;
        private Mannequin body;
        private LivingEntity target;
        private Chunk chunk;
        private long readyAt;
        private long turnAt;
        private long attackAt;
        private long healAt;
        private float heading;

        private Bot(String name) {
            this.name = name;
            weapon = name.hashCode() % 3 == 0 ? Material.IRON_SWORD : Material.STONE_SWORD;
        }

        private void remove() {
            if (body != null) body.remove();
            body = null;
            target = null;
            chunk = null;
        }

        private boolean canStayAt(Location at) {
            int x = at.getBlockX();
            int z = at.getBlockZ();
            return chunk != null && at.getWorld() == chunk.getWorld()
                    && (x >> 4) == chunk.getX() && (z >> 4) == chunk.getZ() && insideChunk(x, z);
        }
    }
}
