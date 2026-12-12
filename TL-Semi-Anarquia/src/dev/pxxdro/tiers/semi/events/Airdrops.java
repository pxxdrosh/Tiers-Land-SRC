package dev.pxxdro.tiers.semi.events;

import dev.pxxdro.tiers.semi.pvp.Combat;
import dev.pxxdro.tiers.semi.pvp.PvpLedger;
import dev.pxxdro.tiers.semi.rp.PackText;
import dev.pxxdro.tiers.semi.teleport.SafeSurface;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.logging.Level;

public final class Airdrops implements Listener {
    private static final String CRATE_ID = "last:sma_airdrop";
    private static final Particle.DustOptions DUST = new Particle.DustOptions(Color.fromRGB(168, 85, 247), 1.25f);

    private final JavaPlugin plugin;
    private final PackText text;
    private final PvpLedger ledger;
    private final Combat combat;
    private final SafeSurface surface;
    private final NamespacedKey crateKey;
    private final NamespacedKey tierKey;
    private final NamespacedKey serialKey;
    private final boolean automatic;
    private final String worldName;
    private final int radius;
    private final int minimumDistance;
    private final int duration;
    private final int unlock;
    private final Map<Quality, Tier> tiers = new EnumMap<>(Quality.class);
    private final long interval;
    private long nextStart;
    private Object search;
    private Drop active;

    public Airdrops(JavaPlugin plugin, PackText text, PvpLedger ledger, Combat combat, SafeSurface surface) {
        this.plugin = plugin;
        this.text = text;
        this.ledger = ledger;
        this.combat = combat;
        this.surface = surface;
        crateKey = new NamespacedKey(plugin, "airdrop_crate");
        tierKey = new NamespacedKey(plugin, "airdrop_tier");
        serialKey = new NamespacedKey(plugin, "airdrop_serial");
        ConfigurationSection config = plugin.getConfig();
        automatic = config.getBoolean("airdrop.enabled", true);
        worldName = config.getString("airdrop.world", "world");
        radius = Math.clamp(config.getInt("airdrop.radius", 3500), 1, 29_999_980);
        minimumDistance = Math.clamp(config.getInt("airdrop.minimum-distance-from-spawn", 150), 0, radius);
        duration = Math.max(5, config.getInt("airdrop.duration-seconds", 420));
        unlock = Math.clamp(config.getInt("airdrop.unlock-seconds", 25), 0, duration - 1);
        var common = readLoot(config, "airdrop.loot", List.of(new Loot(Material.DIAMOND, 3, 6, 1, Map.of())));
        configure(config, Quality.COMMON, 65, config.getInt("airdrop.crate-credits", 100), config.getInt("airdrop.loot-rolls", 4), common);
        configure(config, Quality.RARE, 28, 200, 5, readLoot(config, "airdrop.rare-loot", common));
        configure(config, Quality.LEGENDARY, 7, 425, 7, readLoot(config, "airdrop.legendary-loot", tiers.get(Quality.RARE).loot));
        interval = Math.max(1L, config.getInt("airdrop.interval-minutes", 45)) * 60;
        nextStart = EventTime.now() + Math.max(1L, config.getInt("airdrop.first-start-minutes", 8)) * 60;
    }

    public void start(Consumer<String> reply) {
        if (active != null || search != null) {
            reply.accept("&cJá existe um airdrop ativo ou em preparação.");
            return;
        }
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            reply.accept("&cO mundo dos airdrops está indisponível.");
            return;
        }
        Object ticket = new Object();
        Location origin = world.getSpawnLocation();
        search = ticket;
        nextStart = EventTime.now() + interval;
        reply.accept("&dProcurando uma área segura para o airdrop.");
        surface.find(world, radius, 48, () -> search == ticket, at -> {
            double dx = at.getX() - origin.getX();
            double dz = at.getZ() - origin.getZ();
            return dx * dx + dz * dz >= (double) minimumDistance * minimumDistance && !combat.protectedSpawn(at);
        }, at -> {
            search = null;
            if (at == null) reply.accept("&cNenhum local seguro para o airdrop foi encontrado.");
            else spawn(at);
        });
    }

    public void tick(long now) {
        Drop drop = active;
        if (drop == null) {
            if (automatic && search == null && now >= nextStart && !Bukkit.getOnlinePlayers().isEmpty()) {
                nextStart = now + interval;
                start(message -> plugin.getLogger().info(message));
            }
            return;
        }
        if (now >= drop.expires || !drop.interaction.isValid()) {
            stop("&7O airdrop foi encerrado.");
            return;
        }
        String state = now < drop.unlocks ? "&eAbre em " + (drop.unlocks - now) + "s" : "&aClique para coletar";
        drop.label.text(text.legacy(drop.quality.color + "&lAIRDROP " + drop.quality.label + "\n" + state));
        drop.at.getWorld().spawnParticle(Particle.DUST, drop.at.clone().add(0, 0.8, 0), 14, 0.65, 0.8, 0.65, DUST);
    }

    public String status(long now) {
        if (active != null) return "&fAtivo em &d" + EventTime.coordinates(active.at)
                + " &8· &f" + EventTime.duration(active.expires - now);
        if (search != null) return "&eProcurando ponto de entrega";
        return automatic ? "&7Próximo em &f" + EventTime.duration(nextStart - now) : "&7Agendamento desligado";
    }

    public boolean stop(String announcement) {
        boolean running = active != null || search != null;
        search = null;
        if (active != null) {
            Drop drop = active;
            active = null;
            drop.entities.forEach(Entity::remove);
            if (drop.ticket) drop.chunk.removePluginChunkTicket(plugin);
        }
        if (running && announcement != null) Bukkit.broadcast(text.legacy("&8[&dAirdrop&8] " + announcement));
        return running;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClick(PlayerInteractEntityEvent event) {
        handleClick(event);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClickAt(PlayerInteractAtEntityEvent event) {
        handleClick(event);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onOpenCrate(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND
                || (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)) return;
        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItemInMainHand();
        if (!item.getPersistentDataContainer().has(crateKey, PersistentDataType.BYTE)) return;
        event.setCancelled(true);
        if (!canClaim(player)) return;

        Quality quality = Quality.fromId(item.getPersistentDataContainer().get(tierKey, PersistentDataType.STRING));
        Tier tier = tiers.get(quality);
        String rawSerial = item.getPersistentDataContainer().get(serialKey, PersistentDataType.STRING);
        UUID serial;
        try {
            serial = rawSerial == null ? UUID.randomUUID() : UUID.fromString(rawSerial);
        } catch (IllegalArgumentException error) {
            player.sendMessage(text.legacy("&cEsta caixa tem uma identificação inválida."));
            return;
        }
        if (rawSerial == null) {
            ItemStack remainder = null;
            if (item.getAmount() > 1) {
                remainder = item.clone().subtract();
                item = item.asOne();
            }
            item.editPersistentDataContainer(data -> data.set(serialKey, PersistentDataType.STRING, serial.toString()));
            player.getInventory().setItemInMainHand(item);
            if (remainder != null) give(player, remainder);
        }
        PvpLedger.CrateReward reward = ledger.redeem(serial, player.getUniqueId(), tier.credits);
        if (reward.status() == PvpLedger.CrateStatus.UNAVAILABLE) {
            player.sendMessage(text.legacy("&cOs créditos estão indisponíveis. Sua caixa foi preservada."));
            return;
        }

        item.subtract();
        player.getInventory().setItemInMainHand(item.isEmpty() ? ItemStack.empty() : item);
        if (reward.status() == PvpLedger.CrateStatus.ALREADY_OPENED) {
            player.sendMessage(text.legacy("&cEsta caixa já foi resgatada."));
            return;
        }
        for (int index = 0; index < tier.rolls; index++) {
            Tier pool = index == 0 || ThreadLocalRandom.current().nextBoolean() ? tier : tiers.get(quality.previous());
            give(player, rollLoot(pool));
        }
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
        player.sendMessage(text.legacy("&8[&dAirdrop&8] " + quality.color + "Caixa " + quality.label
                + " aberta &8· &6+" + reward.credits() + " créditos &8· &d" + tier.rolls + " recompensas"));
    }

    private void handleClick(PlayerInteractEntityEvent event) {
        Drop drop = active;
        if (drop == null || !event.getRightClicked().equals(drop.interaction)) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND || !canClaim(player)) return;
        long now = EventTime.now();
        if (now >= drop.expires) {
            stop("&7O airdrop expirou.");
            return;
        }
        if (!player.getWorld().equals(drop.at.getWorld()) || player.getLocation().distanceSquared(drop.at) > 25) return;
        if (now < drop.unlocks) {
            player.sendActionBar(text.legacy("&eO airdrop abre em " + (drop.unlocks - now) + "s."));
            return;
        }
        ItemStack crate = crate(drop.quality);
        crate.editPersistentDataContainer(data -> data.set(serialKey, PersistentDataType.STRING, UUID.randomUUID().toString()));
        stop("&f" + player.getName() + " &7coletou a caixa de suprimentos!");
        give(player, crate);
        player.sendMessage(text.legacy("&7Segure a caixa na mão principal e clique direito para receber os créditos e o loot."));
        player.playSound(player.getLocation(), Sound.BLOCK_BARREL_OPEN, 1, 1);
    }

    private void spawn(Location at) {
        World world = at.getWorld();
        Quality quality = chooseQuality();
        Chunk chunk = at.getChunk();
        boolean ticket = chunk.addPluginChunkTicket(plugin);
        List<Entity> entities = new ArrayList<>();
        try {
            entities.add(world.spawn(at.clone().add(0, 0.65, 0), ItemDisplay.class, display -> {
                display.setPersistent(false);
                display.setBillboard(Display.Billboard.VERTICAL);
                display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                display.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(),
                        new Vector3f(1.85f), new AxisAngle4f()));
                display.setGlowing(true);
                display.setGlowColorOverride(quality.glow);
                display.setItemStack(crate(quality));
            }));
            TextDisplay label = world.spawn(at.clone().add(0, 1.9, 0), TextDisplay.class, display -> {
                display.setPersistent(false);
                display.setBillboard(Display.Billboard.CENTER);
                display.setShadowed(true);
                display.text(text.legacy(quality.color + "&lAIRDROP " + quality.label));
            });
            entities.add(label);
            Interaction interaction = world.spawn(at, Interaction.class, entity -> {
                entity.setPersistent(false);
                entity.setInteractionWidth(1.1f);
                entity.setInteractionHeight(1.15f);
                entity.setResponsive(true);
            });
            entities.add(interaction);
            long now = EventTime.now();
            active = new Drop(at, now + unlock, now + duration, chunk, ticket, List.copyOf(entities), label, interaction, quality);
            Bukkit.broadcast(text.legacy("&8[&dAirdrop&8] " + quality.color + "Caixa " + quality.label + " &fem &d" + EventTime.coordinates(at)
                    + "&f. A caixa fica disponível em &e" + unlock + "s&f."));
        } catch (RuntimeException error) {
            entities.forEach(Entity::remove);
            if (ticket) chunk.removePluginChunkTicket(plugin);
            plugin.getLogger().log(Level.WARNING, "Falha ao criar o airdrop.", error);
        }
    }

    private ItemStack crate(Quality quality) {
        Tier tier = tiers.get(quality);
        ItemStack crate = text.item(CRATE_ID, new ItemStack(Material.CHEST));
        crate.editMeta(meta -> {
            meta.displayName(text.legacy(quality.color + "&lCaixa de Airdrop " + quality.label).decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(text.legacy("&7Suprimentos do Semi-Anarquia").decoration(TextDecoration.ITALIC, false),
                    text.legacy("&6" + tier.credits + " créditos &8· &d" + tier.rolls + " itens sorteados").decoration(TextDecoration.ITALIC, false),
                    text.legacy("&fClique direito para abrir").decoration(TextDecoration.ITALIC, false)));
            meta.getPersistentDataContainer().set(crateKey, PersistentDataType.BYTE, (byte) 1);
            meta.getPersistentDataContainer().set(tierKey, PersistentDataType.STRING, quality.id);
        });
        return crate;
    }

    private ItemStack rollLoot(Tier tier) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        int pick = random.nextInt(tier.totalWeight);
        for (Loot entry : tier.loot) {
            if (pick < entry.weight) {
                ItemStack item = new ItemStack(entry.material, random.nextInt(entry.min, entry.max + 1));
                entry.enchants.forEach((enchant, level) -> {
                    if (enchant.canEnchantItem(item)) item.addEnchantment(enchant, Math.clamp(level, enchant.getStartLevel(), enchant.getMaxLevel()));
                });
                return item;
            }
            pick -= entry.weight;
        }
        throw new IllegalStateException("Tabela de loot do airdrop inconsistente.");
    }

    private Quality chooseQuality() {
        int total = tiers.values().stream().mapToInt(Tier::weight).sum();
        if (total == 0) return Quality.COMMON;
        int pick = ThreadLocalRandom.current().nextInt(total);
        for (Quality quality : Quality.values()) {
            int weight = tiers.get(quality).weight;
            if (pick < weight) return quality;
            pick -= weight;
        }
        return Quality.COMMON;
    }

    private void configure(ConfigurationSection config, Quality quality, int weight, int credits, int rolls, List<Loot> loot) {
        String path = "airdrop.tiers." + quality.id + ".";
        tiers.put(quality, new Tier(Math.clamp(config.getInt(path + "weight", weight), 0, 10_000),
                Math.max(0, config.getInt(path + "credits", credits)), Math.clamp(config.getInt(path + "rolls", rolls), 1, 27),
                loot, loot.stream().mapToInt(Loot::weight).sum()));
    }

    private List<Loot> readLoot(ConfigurationSection config, String path, List<Loot> fallback) {
        List<Loot> entries = new ArrayList<>();
        for (Map<?, ?> row : config.getMapList(path)) {
            Material material = Material.matchMaterial(String.valueOf(row.get("material")));
            if (material == null || material.isAir() || !material.isItem()) continue;
            int min = Math.clamp(readInt(row.get("min"), 1), 1, material.getMaxStackSize());
            int max = Math.clamp(readInt(row.get("max"), min), min, material.getMaxStackSize());
            int weight = Math.clamp(readInt(row.get("weight"), 1), 1, 10_000);
            Map<Enchantment, Integer> enchants = new HashMap<>();
            if (row.get("enchantments") instanceof Map<?, ?> values) {
                values.forEach((key, level) -> {
                    NamespacedKey enchantKey = NamespacedKey.fromString(String.valueOf(key));
                    Enchantment enchant = enchantKey == null ? null : RegistryAccess.registryAccess()
                            .getRegistry(RegistryKey.ENCHANTMENT).get(enchantKey);
                    if (enchant != null && level instanceof Number number) enchants.put(enchant, number.intValue());
                });
            }
            entries.add(new Loot(material, min, max, weight, Map.copyOf(enchants)));
        }
        return entries.isEmpty() ? fallback : List.copyOf(entries);
    }

    private static int readInt(Object raw, int fallback) {
        return raw instanceof Number value ? value.intValue() : fallback;
    }

    private static void give(Player player, ItemStack item) {
        player.getInventory().addItem(item).values().forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
    }

    private static boolean canClaim(Player player) {
        return player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE;
    }

    private record Drop(Location at, long unlocks, long expires, Chunk chunk, boolean ticket, List<Entity> entities,
                        TextDisplay label, Interaction interaction, Quality quality) {}
    private record Loot(Material material, int min, int max, int weight, Map<Enchantment, Integer> enchants) {}
    private record Tier(int weight, int credits, int rolls, List<Loot> loot, int totalWeight) {}

    private enum Quality {
        COMMON("common", "Comum", "&d", Color.fromRGB(168, 85, 247)),
        RARE("rare", "Rara", "&b", Color.fromRGB(56, 190, 245)),
        LEGENDARY("legendary", "Lendária", "&6", Color.fromRGB(255, 175, 36));

        private final String id;
        private final String label;
        private final String color;
        private final Color glow;

        Quality(String id, String label, String color, Color glow) {
            this.id = id;
            this.label = label;
            this.color = color;
            this.glow = glow;
        }

        private Quality previous() {
            return this == LEGENDARY ? RARE : COMMON;
        }

        private static Quality fromId(String value) {
            for (Quality quality : values()) if (quality.id.equals(value)) return quality;
            return COMMON;
        }
    }
}
