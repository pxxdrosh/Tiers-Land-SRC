package dev.pxxdro.tiers.semi.survival;

import dev.pxxdro.tiers.semi.rp.PackText;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.server.TabCompleteEvent;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

public final class CommandPolicy implements Listener {
    private final PackText text;
    private final Set<String> denied;

    public CommandPolicy(ConfigurationSection config, PackText text) {
        this.text = text;
        denied = config.getStringList("command-policy.restricted").stream()
                .map(CommandPolicy::label).filter(root -> !root.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (canInspect(event.getPlayer()) || !blocked(event.getMessage())) return;
        event.setCancelled(true);
        event.getPlayer().sendMessage(text.legacy("&cEsse comando é reservado à equipe."));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSendCommands(PlayerCommandSendEvent event) {
        if (!canInspect(event.getPlayer())) event.getCommands().removeIf(this::blocked);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTab(TabCompleteEvent event) {
        if (!(event.getSender() instanceof Player player) || canInspect(player)) return;
        if (blocked(event.getBuffer())) event.setCancelled(true);
        else if (!event.getBuffer().contains(" ")) {
            event.setCompletions(event.getCompletions().stream().filter(completion -> !blocked(completion)).toList());
        }
    }

    private boolean blocked(String command) {
        return denied.contains(label(command));
    }

    private static boolean canInspect(Player player) {
        return Perks.staff(player) || player.hasPermission("tlsemi.commands.inspect");
    }

    static String label(String command) {
        String root = command.stripLeading().split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        if (root.startsWith("/")) root = root.substring(1);
        return root.substring(root.lastIndexOf(':') + 1);
    }
}
