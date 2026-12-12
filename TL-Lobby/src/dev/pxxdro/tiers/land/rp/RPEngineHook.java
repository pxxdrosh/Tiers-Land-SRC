package dev.pxxdro.tiers.land.rp;

import ai.resourcepack.engine.RPEnginePlugin;
import ai.resourcepack.engine.api.ContentId;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class RPEngineHook {

    private static final Pattern HEX_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private static final LegacyComponentSerializer LEGACY_SERIALIZER = LegacyComponentSerializer.builder()
            .character('§')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private RPEnginePlugin engine;
    private Method papiSetPlaceholders;
    private boolean papiChecked;

    public void init() {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("RPEngine");
        if (plugin instanceof RPEnginePlugin rp && plugin.isEnabled()) {
            this.engine = rp;
        } else {
            this.engine = null;
        }
        initPlaceholderApi();
    }

    public boolean isAvailable() {
        return engine != null;
    }

    public boolean hasIcon(String rawIconToken) {
        if (engine == null || rawIconToken == null) {
            return false;
        }
        String trimmed = rawIconToken.trim();
        if (trimmed.startsWith(":") && trimmed.endsWith(":") && trimmed.length() > 2) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        Optional<ContentId> id = ContentId.parse(trimmed);
        return id.isPresent() && engine.icons().info(id.get()).isPresent();
    }

    public Optional<ItemStack> createItem(String idString) {
        if (engine == null || idString == null || idString.isBlank()) {
            return Optional.empty();
        }
        Optional<ContentId> id = ContentId.parse(idString.trim());
        return id.flatMap(cid -> engine.items().create(cid));
    }

    public Component screenTitle(String screenIcon, String fallback) {
        if (engine != null && hasIcon(screenIcon)) {
            return Component.text("\uF905\uF904").append(toComponent("&f" + screenIcon));
        }
        return toComponent(fallback);
    }

    public String formatIcons(String input) {
        if (engine == null || input == null || input.isEmpty()) {
            return input == null ? "" : input;
        }
        return engine.icons().formatNow(input);
    }

    public String formatTextEffects(String input) {
        if (engine == null || input == null || input.isEmpty()) {
            return input == null ? "" : input;
        }
        return engine.textEffects().format(input);
    }

    public String playerHead(Player player) {
        if (engine == null || player == null) {
            return "";
        }
        try {
            String head = engine.overlays().head(player.getName(), "");
            return head != null ? head : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    public boolean showScoreboard(Player player, String idString) {
        if (engine == null || player == null || idString == null) {
            return false;
        }
        Optional<ContentId> id = ContentId.parse(idString);
        return id.isPresent() && engine.scoreboards().show(player, id.get());
    }

    public void resetScoreboard(Player player) {
        if (engine != null && player != null) {
            engine.scoreboards().reset(player);
        }
    }

    public String applyPlaceholderApi(Player player, String input) {
        if (papiSetPlaceholders == null || player == null || input == null) {
            return input;
        }
        try {
            Object res = papiSetPlaceholders.invoke(null, player, input);
            return res instanceof String s ? s : input;
        } catch (Throwable ignored) {
            return input;
        }
    }

    public Component toComponent(String raw) {
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }
        String processed = formatTextEffects(formatIcons(raw));
        processed = translateColors(processed);
        return LEGACY_SERIALIZER.deserialize(processed);
    }

    public Component toItemComponent(String raw) {
        return toComponent(raw).decoration(TextDecoration.ITALIC, false);
    }

    public static String translateColors(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        Matcher matcher = HEX_PATTERN.matcher(input);
        StringBuilder sb = new StringBuilder(input.length() + 16);
        while (matcher.find()) {
            String hex = matcher.group(1);
            StringBuilder replacement = new StringBuilder("§x");
            for (char c : hex.toCharArray()) {
                replacement.append('§').append(c);
            }
            matcher.appendReplacement(sb, replacement.toString());
        }
        matcher.appendTail(sb);

        char[] chars = sb.toString().toCharArray();
        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] == '&' && isColorChar(chars[i + 1])) {
                chars[i] = '§';
                chars[i + 1] = Character.toLowerCase(chars[i + 1]);
            }
        }
        return new String(chars);
    }

    private static boolean isColorChar(char c) {
        return (c >= '0' && c <= '9')
                || (c >= 'a' && c <= 'f')
                || (c >= 'A' && c <= 'F')
                || (c >= 'k' && c <= 'o')
                || (c >= 'K' && c <= 'O')
                || c == 'r' || c == 'R'
                || c == 'x' || c == 'X';
    }

    private void initPlaceholderApi() {
        if (papiChecked) {
            return;
        }
        papiChecked = true;
        Plugin papi = Bukkit.getPluginManager().getPlugin("PlaceholderAPI");
        if (papi == null || !papi.isEnabled()) {
            return;
        }
        try {
            Class<?> clazz = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
            papiSetPlaceholders = clazz.getMethod("setPlaceholders", Player.class, String.class);
        } catch (Throwable ignored) {
            papiSetPlaceholders = null;
        }
    }
}
