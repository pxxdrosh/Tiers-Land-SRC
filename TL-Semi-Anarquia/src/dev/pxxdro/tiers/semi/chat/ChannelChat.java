package dev.pxxdro.tiers.semi.chat;

import dev.pxxdro.tiers.semi.display.Tags;
import dev.pxxdro.tiers.semi.guild.Guilds;
import dev.pxxdro.tiers.semi.rp.BedrockClients;
import dev.pxxdro.tiers.semi.rp.PackText;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;

public final class ChannelChat implements Listener {
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private final JavaPlugin plugin;
    private final PackText text;
    private final Tags tags;
    private final Guilds guilds;
    private final BedrockClients clients;
    private final Channel defaultChannel;
    private final double radiusSquared;
    private final String format;
    private final Map<Channel, String> channelPrefixes;
    private final Map<UUID, Channel> selected = new HashMap<>();

    public ChannelChat(JavaPlugin plugin, PackText text, Tags tags, Guilds guilds, BedrockClients clients) {
        this.plugin = plugin;
        this.text = text;
        this.tags = tags;
        this.guilds = guilds;
        this.clients = clients;
        ConfigurationSection config = plugin.getConfig();
        Channel configured = Channel.from(config.getString("chat.default-channel", "local"));
        defaultChannel = configured == null ? Channel.LOCAL : configured;
        double radius = Math.max(1, config.getDouble("chat.local-radius", 100));
        radiusSquared = radius * radius;
        String configuredFormat = config.getString("chat.format", "%prefix%%name_color%%player%&f: %message%");
        format = withPlayerIdentity(configuredFormat);
        channelPrefixes = Map.of(Channel.LOCAL, config.getString("chat.local-prefix", "&8[&eL&8] "),
                Channel.GLOBAL, config.getString("chat.global-prefix", "&8[&aG&8] "));
    }

    public void registerCommands() {
        BasicCommand global = (source, args) -> shortcut(source.getSender(), Channel.GLOBAL, args);
        String globalDescription = "Fala no chat global ou seleciona esse canal.";
        plugin.registerCommand("global", globalDescription, global);
        plugin.registerCommand("g", globalDescription, global);
        plugin.registerCommand("local", "Fala no chat local ou seleciona esse canal.", List.of("l"),
                (source, args) -> shortcut(source.getSender(), Channel.LOCAL, args));
        plugin.registerCommand("channel", "Mostra ou muda o canal de chat ativo.", List.of("ch", "canal"), new BasicCommand() {
            @Override
            public void execute(CommandSourceStack source, String[] args) {
                chooseChannel(source.getSender(), args);
            }

            @Override
            public Collection<String> suggest(CommandSourceStack source, String[] args) {
                if (args.length > 1) return List.of();
                String input = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
                return List.of("local", "global").stream().filter(name -> name.startsWith(input)).toList();
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player sender = event.getPlayer();
        ChatDispatch dispatch;
        try {
            dispatch = Bukkit.isPrimaryThread() ? prepareChat(sender)
                    : Bukkit.getScheduler().callSyncMethod(plugin, () -> prepareChat(sender)).get();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            event.setCancelled(true);
            return;
        } catch (ExecutionException | IllegalStateException error) {
            event.setCancelled(true);
            plugin.getLogger().log(Level.WARNING, "Falha ao preparar a mensagem de chat.", error);
            return;
        }
        if (dispatch == null) {
            event.setCancelled(true);
            return;
        }
        if (dispatch.localAudience() != null) {
            event.viewers().removeIf(viewer -> viewer instanceof Player player
                    && !dispatch.localAudience().contains(player.getUniqueId()));
        }
        event.renderer((source, displayName, message, viewer) -> {
            boolean bedrock = viewer instanceof Player player && dispatch.bedrockAudience().contains(player.getUniqueId());
            return (bedrock ? dispatch.bedrockLine() : dispatch.javaLine()).render(message);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        selected.remove(event.getPlayer().getUniqueId());
    }

    private void shortcut(CommandSender sender, Channel channel, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(text.legacy("&cApenas jogadores podem usar este comando."));
            return;
        }
        String content = String.join(" ", args).strip();
        if (content.isEmpty()) {
            select(player, channel);
            return;
        }

        Component body = Component.text(content);
        Component message = prepareLine(player, channel, false).render(body);
        Component compact = prepareLine(player, channel, true).render(body);
        Location origin = player.getLocation();
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (channel == Channel.GLOBAL || inRange(origin, viewer)) viewer.sendMessage(clients.isBedrock(viewer) ? compact : message);
        }
        Bukkit.getConsoleSender().sendMessage(message);
    }

    private void chooseChannel(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(text.legacy("&cApenas jogadores podem usar este comando."));
            return;
        }
        if (args.length == 0) {
            player.sendMessage(text.legacy("&dCanal ativo: &f" + current(player).label + " &8· &7/ch <local|global>"));
            return;
        }
        Channel channel = args.length == 1 ? Channel.from(args[0]) : null;
        if (channel == null) {
            player.sendMessage(text.legacy("&cUse /ch <local|global>."));
            return;
        }
        select(player, channel);
    }

    private void select(Player player, Channel channel) {
        selected.put(player.getUniqueId(), channel);
        player.sendMessage(text.legacy("&dCanal ativo: &f" + channel.label + "&d."));
    }

    private Channel current(Player player) {
        return selected.getOrDefault(player.getUniqueId(), defaultChannel);
    }

    private boolean inRange(Location origin, Player viewer) {
        Location destination = viewer.getLocation();
        return origin.getWorld() == destination.getWorld() && origin.distanceSquared(destination) <= radiusSquared;
    }

    private ChatDispatch prepareChat(Player sender) {
        if (!sender.isOnline()) return null;
        Channel channel = current(sender);
        ChatLine javaLine = prepareLine(sender, channel, false);
        ChatLine bedrockLine = prepareLine(sender, channel, true);
        Location origin = channel == Channel.LOCAL ? sender.getLocation() : null;
        Set<UUID> audience = new HashSet<>();
        Set<UUID> bedrockAudience = new HashSet<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (origin != null && !inRange(origin, player)) continue;
            if (origin != null) audience.add(player.getUniqueId());
            if (clients.isBedrock(player)) bedrockAudience.add(player.getUniqueId());
        }
        return new ChatDispatch(javaLine, bedrockLine, origin == null ? null : Set.copyOf(audience), Set.copyOf(bedrockAudience));
    }

    private ChatLine prepareLine(Player player, Channel channel, boolean bedrock) {
        Tags.Rank rank = tags.resolve(player);
        String prefix = bedrock ? tags.textPrefix(rank) : tags.prefix(rank);
        String formatted = channelPrefixes.get(channel) + format.replace("%prefix%", prefix)
                .replace("%name_color%", rank.nameColor()).replace("%player%", player.getName() + guilds.suffix(player.getUniqueId()));
        int marker = formatted.indexOf("%message%");
        boolean allowColors = player.hasPermission("tlsemi.chat.color") || player.hasPermission("tllobby.chat.color");
        String before = formatted.substring(0, marker);
        String after = formatted.substring(marker + "%message%".length());
        return new ChatLine(bedrock ? text.bedrock(before, false) : text.render(before),
                bedrock ? text.bedrock(after, false) : text.render(after), allowColors, text);
    }

    private static String withPlayerIdentity(String configured) {
        String format = configured.contains("%message%") ? configured : configured + "%message%";
        if (!format.contains("%player%")) format = format.replace("%message%", "%player%&f: %message%");
        String identity = format.contains("%name_color%") ? "%player%" : "%name_color%%player%";
        if (!format.contains("%prefix%")) identity = "%prefix%" + identity;
        return format.replace("%player%", identity);
    }

    private record ChatDispatch(ChatLine javaLine, ChatLine bedrockLine, Set<UUID> localAudience, Set<UUID> bedrockAudience) {}

    private record ChatLine(Component before, Component after, boolean allowColors, PackText text) {
        Component render(Component message) {
            Component body = allowColors ? text.legacy(PLAIN.serialize(message)) : message;
            return before.append(body).append(after);
        }
    }

    private enum Channel {
        LOCAL("local", "l"), GLOBAL("global", "g");

        private final String label;
        private final String alias;

        Channel(String label, String alias) {
            this.label = label;
            this.alias = alias;
        }

        static Channel from(String value) {
            return Arrays.stream(values()).filter(channel -> channel.label.equalsIgnoreCase(value)
                    || channel.alias.equalsIgnoreCase(value)).findFirst().orElse(null);
        }
    }
}
