package dev.pxxdro.tiers.semi.rp;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.logging.Level;

public final class BedrockClients {
    private final Predicate<UUID> geyser;
    private final Predicate<UUID> floodgate;
    private final List<String> prefixes;
    private final boolean icons;

    public BedrockClients(JavaPlugin plugin) {
        var manager = plugin.getServer().getPluginManager();
        geyser = bridge(plugin, manager.getPlugin("Geyser-Spigot"), "org.geysermc.geyser.api.GeyserApi", "api", "connectionByUuid");
        floodgate = bridge(plugin, manager.getPlugin("floodgate"), "org.geysermc.floodgate.api.FloodgateApi",
                "getInstance", "isFloodgatePlayer");
        prefixes = plugin.getConfig().getStringList("bedrock.player-prefixes").stream().filter(s -> !s.isBlank()).toList();
        icons = plugin.getConfig().getBoolean("bedrock.fixed-icons", false);
    }

    public boolean isBedrock(Player player) {
        UUID id = player.getUniqueId();
        return floodgateUuid(id) || prefixes.stream().anyMatch(prefix -> player.getName().startsWith(prefix))
                || geyser.test(id) || floodgate.test(id);
    }

    public boolean usesFixedIcons() {
        return icons;
    }

    static boolean floodgateUuid(UUID id) {
        return id.getMostSignificantBits() == 0L && id.getLeastSignificantBits() != 0L;
    }

    private static Predicate<UUID> bridge(JavaPlugin owner, Plugin provider, String className, String acquire, String method) {
        if (provider == null || !provider.isEnabled()) return id -> false;
        try {
            Class<?> type = Class.forName(className, true, provider.getClass().getClassLoader());
            Method getApi = type.getMethod(acquire);
            Method check = type.getMethod(method, UUID.class);
            return id -> {
                try {
                    Object api = getApi.invoke(null);
                    if (api == null) return false;
                    Object result = check.invoke(api, id);
                    return result instanceof Boolean value ? value : result != null;
                } catch (ReflectiveOperationException | LinkageError error) {
                    return false;
                }
            };
        } catch (ReflectiveOperationException | LinkageError error) {
            owner.getLogger().log(Level.FINE, "API de detecção Bedrock indisponível em " + provider.getName(), error);
            return id -> false;
        }
    }
}
