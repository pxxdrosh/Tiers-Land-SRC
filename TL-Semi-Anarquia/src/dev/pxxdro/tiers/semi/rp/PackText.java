package dev.pxxdro.tiers.semi.rp;

import ai.resourcepack.engine.RPEnginePlugin;
import ai.resourcepack.engine.api.ContentId;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.regex.Pattern;

public final class PackText {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final Pattern COLOR_MARKER = Pattern.compile("&(?=[0-9a-fk-orx#])", Pattern.CASE_INSENSITIVE);
    private static final Pattern ICON_TOKEN = Pattern.compile(":[a-z0-9_./-]+:[a-z0-9_./-]+:");
    private static final Pattern PRIVATE_USE = Pattern.compile("\\p{Co}");
    private static final Map<String, String> BEDROCK_ICONS = Map.of(
            ":last:raposa:", "\uF3A0",
            ":last:caveira:", "\uF3A1",
            ":last:tempo:", "\uF3A2",
            ":last:jogadores:", "\uF3A3",
            ":last:cash:", "\uF3A4"
    );
    private static final Map<String, String> FALLBACKS = Map.of(
            ":last:raposa:", "&d▸",
            ":last:caveira:", "&c✖",
            ":last:tempo:", "&e◷",
            ":last:jogadores:", "&a▪"
    );
    private final EngineBridge engine;

    public PackText(PluginManager plugins) {
        Plugin plugin = plugins.getPlugin("RPEngine");
        engine = plugin != null && plugin.isEnabled() ? new EngineBridge(plugin) : null;
    }

    public boolean hasIcon(String token) {
        return engine != null && ICON_TOKEN.matcher(token).matches() && engine.hasIcon(token);
    }

    public Component logo(String value, String fallback) {
        return ICON_TOKEN.matcher(value.trim()).matches() && !hasIcon(value.trim())
                ? render(fallback) : render(value);
    }

    public Component render(String value) {
        String formatted = ICON_TOKEN.matcher(value).replaceAll(match -> {
            String token = match.group();
            return hasIcon(token) ? token : FALLBACKS.getOrDefault(token, token);
        });
        if (engine != null) formatted = engine.format(formatted);
        return legacy(formatted);
    }

    public Component legacy(String value) {
        return LEGACY.deserialize(COLOR_MARKER.matcher(value).replaceAll("§"));
    }

    public Component bedrock(String value, boolean icons) {
        String safe = PRIVATE_USE.matcher(value).replaceAll("").replace("🪙", ":last:cash:");
        safe = ICON_TOKEN.matcher(safe).replaceAll(match -> {
            String token = match.group();
            if (icons && BEDROCK_ICONS.containsKey(token)) return BEDROCK_ICONS.get(token);
            return token.equals(":last:logo:") ? "&d&lTIERSLAND" : "";
        });
        return legacy(safe);
    }

    public ItemStack item(String id, ItemStack fallback) {
        return engine != null ? engine.item(id, fallback) : fallback;
    }

    private static final class EngineBridge {
        private final RPEnginePlugin plugin;

        private EngineBridge(Plugin plugin) {
            this.plugin = (RPEnginePlugin) plugin;
        }

        private boolean hasIcon(String token) {
            return ContentId.parse(token.substring(1, token.length() - 1))
                    .flatMap(plugin.icons()::info).isPresent();
        }

        private String format(String value) {
            return plugin.textEffects().format(plugin.icons().formatNow(value));
        }

        private ItemStack item(String id, ItemStack fallback) {
            return ContentId.parse(id).flatMap(plugin.items()::create).orElse(fallback);
        }
    }
}
