package dev.pxxdro.tiers.semi.survival;

import dev.pxxdro.tiers.semi.events.EventTime;
import dev.pxxdro.tiers.semi.rp.PackText;
import dev.pxxdro.tiers.semi.teleport.BaseLocation;
import dev.pxxdro.tiers.semi.teleport.WarmupTeleports;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.Location;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Survival implements Listener {
    private final PackText text;
    private final WarmupTeleports teleports;
    private final JavaPlugin plugin;
    private final NamespacedKey homeKey;
    private final int homeLimit;
    private final int vipHomeLimit;
    private final int staffHomeLimit;
    private final Map<String, Kit> kits = new LinkedHashMap<>();

    public Survival(JavaPlugin plugin, PackText text, WarmupTeleports teleports) {
        this.plugin = plugin;
        this.text = text;
        this.teleports = teleports;
        homeKey = new NamespacedKey(plugin, "personal_home");
        homeLimit = Math.clamp(plugin.getConfig().getInt("perks.homes.member", 1), 1, 30);
        vipHomeLimit = Math.clamp(plugin.getConfig().getInt("perks.homes.vip", 3), homeLimit, 30);
        staffHomeLimit = Math.clamp(plugin.getConfig().getInt("perks.homes.staff", 5), vipHomeLimit, 30);
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("kits");
        if (section == null) return;
        for (String id : section.getKeys(false)) {
            ConfigurationSection row = section.getConfigurationSection(id);
            if (row == null || !id.matches("[a-z0-9_-]+")) continue;
            List<ItemStack> items = readItems(row.getMapList("items"));
            if (!items.isEmpty()) kits.put(id, new Kit(new NamespacedKey(plugin, "kit_" + id), items,
                    row.getBoolean("once"), Math.max(0, row.getLong("cooldown-seconds")), row.getString("access", "public")));
        }
    }

    public void register(JavaPlugin plugin) {
        plugin.registerCommand("sethome", "Define sua base pessoal.", (source, args) -> {
            Player player = player(source);
            if (player == null) return;
            String name = homeName(args);
            if (name == null) send(player, "&cUse /sethome [nome] com até 16 letras, números, hífens ou underlines.");
            else setHome(player, name);
        });
        plugin.registerCommand("home", "Teleporta para sua base pessoal.", (source, args) -> {
            Player player = player(source);
            if (player == null) return;
            String name = homeName(args);
            if (name == null) send(player, "&cUse /home [nome].");
            else home(player, name);
        });
        plugin.registerCommand("delhome", "Remove sua base pessoal.", (source, args) -> {
            Player player = player(source);
            if (player == null) return;
            String name = homeName(args);
            if (name == null) send(player, "&cUse /delhome [nome].");
            else if (!player.getPersistentDataContainer().has(homeKey(name), PersistentDataType.STRING)) {
                send(player, "&cEssa home não existe.");
            } else {
                player.getPersistentDataContainer().remove(homeKey(name));
                send(player, "&aHome &f" + name + " &aremovida.");
            }
        });
        plugin.registerCommand("homes", "Lista suas bases pessoais.", (source, args) -> {
            Player player = player(source);
            if (player == null) return;
            List<String> homes = homes(player);
            send(player, "&dHomes &8(" + homes.size() + "/" + limit(player) + ") &8· &f"
                    + (homes.isEmpty() ? "Nenhuma. Use /sethome [nome]." : String.join(", ", homes)));
        });
        plugin.registerCommand("kit", "Lista ou resgata kits básicos.", new BasicCommand() {
            @Override
            public void execute(CommandSourceStack source, String[] args) {
                Player player = player(source);
                if (player != null) kit(player, args);
            }

            @Override
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                if (args.length > 1) return List.of();
                String input = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
                return kits.entrySet().stream().filter(entry -> entry.getKey().startsWith(input)
                        && allowed(source.getSender(), entry.getValue())).map(Map.Entry::getKey).toList();
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void suppressJoin(PlayerJoinEvent event) {
        event.joinMessage(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void suppressQuit(PlayerQuitEvent event) {
        event.quitMessage(null);
    }

    private void setHome(Player player, String name) {
        Location at = player.getLocation();
        if (teleports.locked(player) || !WarmupTeleports.safeBase(at) || !at.getWorld().getWorldBorder().isInside(at)) {
            send(player, "&cDefina sua base em um lugar seguro e fora de combate.");
            return;
        }
        NamespacedKey key = homeKey(name);
        if (!player.getPersistentDataContainer().has(key, PersistentDataType.STRING) && homes(player).size() >= limit(player)) {
            send(player, "&cVocê atingiu o limite de " + limit(player) + " homes. Remova uma em /delhome.");
            return;
        }
        player.getPersistentDataContainer().set(key, PersistentDataType.STRING, BaseLocation.from(at).encode());
        send(player, "&aHome &f" + name + " &asalva. Use &f/home " + name + "&a.");
    }

    private void home(Player player, String name) {
        NamespacedKey key = homeKey(name);
        String saved = player.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (saved == null) {
            send(player, "&cEssa home ainda não existe. Use /sethome " + name + ".");
            return;
        }
        BaseLocation base;
        try {
            base = BaseLocation.decode(saved);
        } catch (IllegalArgumentException error) {
            send(player, "&cSua base está inválida. Use /sethome para salvá-la novamente.");
            return;
        }
        teleports.request(player, "a home " + name, () -> saved.equals(
                player.getPersistentDataContainer().get(key, PersistentDataType.STRING)), (active, target) -> target.accept(base.resolve()));
    }

    private void kit(Player player, String[] args) {
        if (args.length != 1) {
            List<String> available = kits.entrySet().stream().filter(entry -> allowed(player, entry.getValue()))
                    .map(Map.Entry::getKey).toList();
            send(player, "&dKits disponíveis &8· &f" + String.join(", ", available) + " &8· &7/kit <nome>");
            return;
        }
        String id = args[0].toLowerCase(Locale.ROOT);
        Kit kit = kits.get(id);
        if (kit == null) {
            send(player, "&cKit desconhecido. Use /kit para ver os disponíveis.");
            return;
        }
        if (!allowed(player, kit)) {
            send(player, "&cVocê não tem acesso a esse kit.");
            return;
        }
        if (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE) {
            send(player, "&cVocê só pode resgatar kits no modo sobrevivência ou aventura.");
            return;
        }
        if (teleports.locked(player)) {
            send(player, "&cVocê só pode resgatar kits fora de combate e do bloqueio por dano.");
            return;
        }
        long now = Instant.now().getEpochSecond();
        Long last = player.getPersistentDataContainer().get(kit.key, PersistentDataType.LONG);
        if (last != null && kit.once) {
            send(player, "&cVocê já resgatou esse kit inicial.");
            return;
        }
        if (last != null && now - last < kit.cooldown) {
            send(player, "&eEsse kit estará disponível em " + EventTime.duration(kit.cooldown - (now - last)) + ".");
            return;
        }
        player.getPersistentDataContainer().set(kit.key, PersistentDataType.LONG, now);
        ItemStack[] rewards = kit.items.stream().map(ItemStack::clone).toArray(ItemStack[]::new);
        var overflow = player.getInventory().addItem(rewards);
        overflow.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
        send(player, "&aKit &f" + id + " &aresgatado." + (overflow.isEmpty() ? "" : " &7O que não coube caiu aos seus pés."));
    }

    private static boolean allowed(org.bukkit.command.CommandSender sender, Kit kit) {
        return switch (kit.access.toLowerCase(Locale.ROOT)) {
            case "public" -> true;
            case "vip" -> Perks.vip(sender);
            case "staff" -> Perks.staff(sender);
            default -> false;
        };
    }

    private int limit(Player player) {
        if (Perks.staff(player)) return staffHomeLimit;
        return Perks.vip(player) ? vipHomeLimit : homeLimit;
    }

    private String homeName(String[] args) {
        if (args.length == 0) return "base";
        if (args.length > 1) return null;
        String normalized = args[0].toLowerCase(Locale.ROOT);
        return normalized.matches("[a-z0-9_-]{1,16}") ? normalized : null;
    }

    private NamespacedKey homeKey(String name) {
        return name.equals("base") ? homeKey : new NamespacedKey(plugin, "home_" + name);
    }

    private List<String> homes(Player player) {
        var data = player.getPersistentDataContainer();
        List<String> names = new ArrayList<>();
        if (data.has(homeKey, PersistentDataType.STRING)) names.add("base");
        for (NamespacedKey key : data.getKeys()) {
            if (key.getNamespace().equals(homeKey.getNamespace()) && key.getKey().startsWith("home_")
                    && data.has(key, PersistentDataType.STRING)) names.add(key.getKey().substring("home_".length()));
        }
        return names.stream().sorted().toList();
    }

    private static List<ItemStack> readItems(List<Map<?, ?>> entries) {
        List<ItemStack> result = new ArrayList<>();
        for (Map<?, ?> entry : entries) {
            Material material = Material.matchMaterial(String.valueOf(entry.get("material")));
            if (material == null || material.isAir() || !material.isItem()) continue;
            int amount = entry.get("amount") instanceof Number count ? count.intValue() : 1;
            result.add(new ItemStack(material, Math.clamp(amount, 1, material.getMaxStackSize())));
        }
        return List.copyOf(result);
    }

    private Player player(CommandSourceStack source) {
        if (source.getSender() instanceof Player player) return player;
        source.getSender().sendMessage(text.legacy("&cApenas jogadores podem usar esse comando."));
        return null;
    }

    private void send(Player player, String message) {
        player.sendMessage(text.legacy(message));
    }

    private record Kit(NamespacedKey key, List<ItemStack> items, boolean once, long cooldown, String access) {}
}
