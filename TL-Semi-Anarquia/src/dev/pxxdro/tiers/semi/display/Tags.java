package dev.pxxdro.tiers.semi.display;

import dev.pxxdro.tiers.semi.rp.PackText;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class Tags {
    private static final Rank MEMBER = new Rank("membro", 999, "", "", "", "&7");
    private final List<Rank> ranks;
    private final PackText text;

    public Tags(ConfigurationSection config, PackText text) {
        this.text = text;
        ConfigurationSection section = config.getConfigurationSection("tablist.ranks");
        List<Rank> configured = new ArrayList<>();
        if (section != null) {
            for (String id : section.getKeys(false)) {
                ConfigurationSection entry = section.getConfigurationSection(id);
                if (entry == null) continue;
                int weight = Math.clamp(entry.getInt("weight", 999), 0, 999);
                configured.add(new Rank(id, weight, entry.getString("permission", ""),
                        entry.getString("prefix", ""), entry.getString("fallback-prefix", ""),
                        entry.getString("name-color", "&7")));
            }
        }
        configured.sort(Comparator.comparingInt(Rank::weight).thenComparing(Rank::id));
        ranks = List.copyOf(configured);
    }

    public Rank resolve(Player player) {
        if (player.isOp() || player.hasPermission("*")) {
            for (Rank rank : ranks) {
                if (rank.id().equals("owner")) return rank;
            }
        }
        for (Rank rank : ranks) {
            if (rank.permission().isBlank() || player.hasPermission(rank.permission())) return rank;
        }
        return MEMBER;
    }

    public String prefix(Rank rank) {
        String prefix = rank.prefix().strip();
        if (prefix.isEmpty()) return rank.fallback();
        if (prefix.startsWith(":") && prefix.endsWith(":") && !text.hasIcon(prefix)) return textPrefix(rank);
        return rank.prefix();
    }

    public Rank member() {
        for (Rank rank : ranks) {
            if (rank.id().equalsIgnoreCase("membro")) return rank;
        }
        return MEMBER;
    }

    public String textPrefix(Rank rank) {
        if (!rank.fallback().isBlank()) return rank.fallback();
        if (rank.prefix().isBlank() || rank.id().equalsIgnoreCase("membro")) return "";
        return rank.nameColor() + "&l" + rank.id().toUpperCase(Locale.ROOT) + " &r";
    }

    String teamName(Rank rank) {
        int index = ranks.indexOf(rank);
        return String.format(Locale.ROOT, "sma%03d_%04d", rank.weight(), Math.max(0, index));
    }

    public record Rank(String id, int weight, String permission, String prefix, String fallback, String nameColor) {}
}
