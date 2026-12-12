package dev.pxxdro.tiers.semi.display;

import dev.pxxdro.tiers.semi.guild.Guilds;
import dev.pxxdro.tiers.semi.rp.BedrockClients;
import dev.pxxdro.tiers.semi.rp.PackText;
import dev.pxxdro.tiers.semi.pvp.PvpLedger;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerShowEntityEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntUnaryOperator;
import java.util.logging.Level;

public final class PlayerDisplay implements Listener {
    private static final ZoneId TIME_ZONE = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final int MAX_LINES = 15;

    private final PackText text;
    private final JavaPlugin plugin;
    private final Tags tags;
    private final Playtime playtime;
    private final PvpLedger ledger;
    private final Guilds guilds;
    private final BedrockClients clients;
    private final NamespacedKey hiddenSidebar;
    private final IntUnaryOperator displayedOnline;
    private final String title;
    private final String fallback;
    private final List<String> lines;
    private final List<String> bedrockLines;
    private final List<String> header;
    private final List<String> footer;
    private final String domain;
    private final String domainGradient;
    private final String region;
    private final String versions;
    private final String serverId;
    private final Map<UUID, PlayerBoard> boards = new HashMap<>();
    private final Set<UUID> styledJavaViewers = new LinkedHashSet<>();
    private Map<UUID, Component> lastTexturedNames = Map.of();
    private PlayerListPackets tabPackets;
    private boolean tabPacketsUnavailable;

    public PlayerDisplay(JavaPlugin plugin, PackText text, Tags tags, Playtime playtime, PvpLedger ledger,
                         Guilds guilds, BedrockClients clients, NamespacedKey hiddenSidebar, IntUnaryOperator displayedOnline) {
        this.plugin = plugin;
        ConfigurationSection config = plugin.getConfig();
        this.text = text;
        this.tags = tags;
        this.playtime = playtime;
        this.ledger = ledger;
        this.guilds = guilds;
        this.clients = clients;
        this.hiddenSidebar = hiddenSidebar;
        this.displayedOnline = displayedOnline;
        title = config.getString("scoreboard.title", ":last:logo:");
        fallback = config.getString("scoreboard.fallback-title", "&#A855F7&lTIERSLAND");
        List<String> configuredLines = new ArrayList<>(config.getStringList("scoreboard.lines"));
        if (configuredLines.stream().noneMatch(line -> line.contains("%credits%"))) {
            int domainLine = configuredLines.indexOf("%domain_gradient%");
            int position = domainLine >= 0 ? domainLine : configuredLines.size();
            if (position > 0 && configuredLines.get(position - 1).isBlank()) position--;
            configuredLines.add(Math.min(position, MAX_LINES - 1), "🪙 &fCréditos: &6%credits%");
        }
        lines = configuredLines.stream().limit(MAX_LINES).toList();
        bedrockLines = lines.stream().filter(line -> !line.isBlank()).toList();
        header = config.getStringList("tablist.header");
        footer = config.getStringList("tablist.footer");
        domain = config.getString("general.domain", "tiers.land");
        domainGradient = gradient(domain);
        region = config.getString("general.region", "São Paulo");
        versions = config.getString("general.versions", "1.21.11+");
        serverId = config.getString("general.server-id", "SMA-01");
    }

    public void update() {
        List<? extends Player> players = List.copyOf(Bukkit.getOnlinePlayers());
        if (players.isEmpty()) return;
        int online = displayedOnline.applyAsInt(players.size());

        ZonedDateTime now = ZonedDateTime.now(TIME_ZONE);
        Set<UUID> bedrockPlayers = new LinkedHashSet<>();
        for (Player player : players) {
            if (clients.isBedrock(player)) bedrockPlayers.add(player.getUniqueId());
        }
        boolean portableTab = !bedrockPlayers.isEmpty();
        Map<UUID, Component> texturedNames = new HashMap<>();
        boolean globalTabChanged = false;
        Map<String, RankTeam> teams = new HashMap<>();
        List<PlayerRank> roster = new ArrayList<>(players.size());
        for (Player player : players) {
            Tags.Rank rank = tags.resolve(player);
            int tabOrder = 1000 - rank.weight();
            if (player.getPlayerListOrder() != tabOrder) player.setPlayerListOrder(tabOrder);
            String rawPrefix = tags.prefix(rank);
            String textPrefix = tags.textPrefix(rank);
            Guilds.Guild guild = guilds.get(player.getUniqueId());
            String suffix = guilds.suffix(player.getUniqueId());
            String teamName = tags.teamName(rank) + (guild == null ? "" : guild.tag());
            RankTeam team = teams.computeIfAbsent(teamName, key -> new RankTeam(text.render(rawPrefix), text.bedrock(textPrefix, false),
                    text.legacy(suffix), nameColor(rank), new LinkedHashSet<>()));
            team.players().add(player.getName());
            Component javaName = tabName(player, team, team.javaPrefix());
            Component globalName = portableTab ? tabName(player, team, team.bedrockPrefix()) : javaName;
            boolean textured = portableTab && !javaName.equals(globalName);
            if (!globalName.equals(player.playerListName()) || (!textured && lastTexturedNames.containsKey(player.getUniqueId()))) {
                player.playerListName(globalName);
                globalTabChanged = true;
            }
            if (textured) texturedNames.put(player.getUniqueId(), javaName);
            boolean bedrock = bedrockPlayers.contains(player.getUniqueId());
            String group = bedrock ? textPrefix : rawPrefix;
            roster.add(new PlayerRank(player, group.isBlank() ? "&7Membro" : group.strip(), bedrock));
        }
        syncTexturedTab(players, bedrockPlayers, texturedNames, globalTabChanged);

        Component javaLogo = text.logo(title, fallback);
        Component bedrockLogo = text.bedrock(fallback, false);
        for (PlayerRank entry : roster) {
            Player player = entry.player();
            boolean bedrock = entry.bedrock();
            Component logo = bedrock ? bedrockLogo : javaLogo;
            List<String> viewerLines = bedrock ? bedrockLines : lines;
            PlayerBoard state = boards.get(player.getUniqueId());
            if (state == null || state.bedrock() != bedrock) {
                Scoreboard previous = state != null && player.getScoreboard() == state.board()
                        ? state.previous() : player.getScoreboard();
                state = createBoard(logo, viewerLines.size(), previous, bedrock,
                        !player.getPersistentDataContainer().has(hiddenSidebar, PersistentDataType.BYTE));
                boards.put(player.getUniqueId(), state);
            }
            if (player.getScoreboard() != state.board()) player.setScoreboard(state.board());
            if (!logo.equals(state.objective().displayName())) state.objective().displayName(logo);

            Map<String, String> values = placeholders(entry, online, now);
            for (int index = 0; index < viewerLines.size(); index++) {
                Score score = state.objective().getScore("line_" + index);
                Component line = render(viewerLines.get(index), values, bedrock);
                if (!line.equals(score.customName())) score.customName(line);
            }
            syncTeams(state.board(), teams, bedrock);
            Component tabHeader = join(header, values, bedrock);
            Component tabFooter = join(footer, values, bedrock);
            if (!tabHeader.equals(player.playerListHeader()) || !tabFooter.equals(player.playerListFooter())) {
                player.sendPlayerListHeaderAndFooter(tabHeader, tabFooter);
            }
        }
    }

    public void toggleSidebar(Player player) {
        var data = player.getPersistentDataContainer();
        boolean visible = data.has(hiddenSidebar, PersistentDataType.BYTE);
        if (visible) data.remove(hiddenSidebar);
        else data.set(hiddenSidebar, PersistentDataType.BYTE, (byte) 1);

        PlayerBoard state = boards.get(player.getUniqueId());
        if (state != null) {
            if (visible) state.objective().setDisplaySlot(DisplaySlot.SIDEBAR);
            else state.board().clearSlot(DisplaySlot.SIDEBAR);
        }
        player.sendMessage(text.legacy(visible ? "&aScoreboard ativada." : "&7Scoreboard desativada."));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        playtime.start(event.getPlayer());
        plugin.getServer().getScheduler().runTask(plugin, this::update);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        playtime.end(event.getPlayer());
        boards.remove(event.getPlayer().getUniqueId());
        styledJavaViewers.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        styledJavaViewers.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onShowPlayer(PlayerShowEntityEvent event) {
        if (event.getEntity() instanceof Player) styledJavaViewers.remove(event.getPlayer().getUniqueId());
    }

    public void close() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            playtime.end(player);
            PlayerBoard state = boards.get(player.getUniqueId());
            if (state != null && player.getScoreboard() == state.board()) {
                player.setScoreboard(state.previous());
                player.playerListName(null);
                player.setPlayerListOrder(0);
                player.sendPlayerListHeaderAndFooter(Component.empty(), Component.empty());
            }
        }
        boards.clear();
        styledJavaViewers.clear();
        lastTexturedNames = Map.of();
    }

    private PlayerBoard createBoard(Component logo, int rows, Scoreboard previous, boolean bedrock, boolean visible) {
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective objective = board.registerNewObjective("TLSemiAnarquia", Criteria.DUMMY, logo);
        objective.numberFormat(NumberFormat.blank());
        for (int index = 0; index < rows; index++) {
            objective.getScore("line_" + index).setScore(rows - index);
        }
        if (visible) objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        return new PlayerBoard(board, objective, previous, bedrock);
    }

    private void syncTeams(Scoreboard board, Map<String, RankTeam> expected, boolean bedrock) {
        for (Team team : board.getTeams()) {
            RankTeam rank = expected.get(team.getName());
            if (rank == null) {
                team.unregister();
            } else {
                for (String entry : team.getEntries()) {
                    if (!rank.players().contains(entry)) team.removeEntry(entry);
                }
            }
        }
        for (Map.Entry<String, RankTeam> entry : expected.entrySet()) {
            Team team = board.getTeam(entry.getKey());
            if (team == null) team = board.registerNewTeam(entry.getKey());
            RankTeam rank = entry.getValue();
            Component prefix = bedrock ? rank.bedrockPrefix() : rank.javaPrefix();
            if (!prefix.equals(team.prefix())) team.prefix(prefix);
            if (!rank.suffix().equals(team.suffix())) team.suffix(rank.suffix());
            if (!team.hasColor() || !rank.color().equals(team.color())) team.color(rank.color());
            for (String player : rank.players()) {
                if (!team.hasEntry(player)) team.addEntry(player);
            }
        }
    }

    private static Component tabName(Player player, RankTeam team, Component prefix) {
        return prefix.append(Component.text(player.getName(), team.color())).append(team.suffix());
    }

    private void syncTexturedTab(List<? extends Player> players, Set<UUID> bedrock, Map<UUID, Component> names, boolean globalChanged) {
        Set<UUID> restorePortable = new LinkedHashSet<>(styledJavaViewers);
        restorePortable.retainAll(bedrock);
        if (globalChanged || !lastTexturedNames.equals(names)) styledJavaViewers.clear();
        lastTexturedNames = names;
        styledJavaViewers.removeAll(bedrock);
        if (tabPacketsUnavailable || names.isEmpty()) return;
        try {
            Object defaultPacket = null;
            for (Player viewer : players) {
                UUID viewerId = viewer.getUniqueId();
                boolean restore = restorePortable.contains(viewerId);
                if (!restore && (bedrock.contains(viewerId) || styledJavaViewers.contains(viewerId))) continue;
                if (tabPackets == null) tabPackets = new PlayerListPackets(plugin.getServer().getClass().getClassLoader());
                Map<UUID, Component> visible = new HashMap<>();
                for (Player target : players) {
                    UUID id = target.getUniqueId();
                    Component name = names.get(id);
                    if (name != null && viewer.canSee(target)) visible.put(id, restore ? target.playerListName() : name);
                }
                if (visible.isEmpty()) continue;
                Object packet;
                if (!restore && visible.size() == names.size()) {
                    if (defaultPacket == null) defaultPacket = tabPackets.displayNames(names);
                    packet = defaultPacket;
                } else {
                    packet = tabPackets.displayNames(visible);
                }
                if (tabPackets.send(viewer, packet) && !restore) styledJavaViewers.add(viewerId);
            }
        } catch (ReflectiveOperationException | LinkageError error) {
            tabPacketsUnavailable = true;
            plugin.getLogger().log(Level.WARNING, "Não foi possível personalizar os cargos do TAB por cliente.", error);
        }
    }

    private NamedTextColor nameColor(Tags.Rank rank) {
        TextColor color = text.legacy(rank.nameColor() + "nick").color();
        return color == null ? NamedTextColor.WHITE : NamedTextColor.nearestTo(color);
    }

    private Map<String, String> placeholders(PlayerRank entry, int online, ZonedDateTime now) {
        Player player = entry.player();
        return Map.ofEntries(
                Map.entry("%date%", DATE.format(now)), Map.entry("%time%", TIME.format(now)),
                Map.entry("%server_id%", serverId), Map.entry("%domain%", domain),
                Map.entry("%domain_gradient%", domainGradient), Map.entry("%region%", region),
                Map.entry("%versions%", versions), Map.entry("%online%", Integer.toString(online)),
                Map.entry("%max%", Integer.toString(Bukkit.getMaxPlayers())),
                Map.entry("%ping%", Integer.toString(player.getPing())),
                Map.entry("%group_tag%", entry.group()),
                Map.entry("%kills%", Long.toString(ledger.scoreboardKills(player))),
                Map.entry("%credits%", Long.toString(ledger.profile(player.getUniqueId()).credits())),
                Map.entry("%playtime%", playtime.display(player))
        );
    }

    private Component join(List<String> values, Map<String, String> placeholders, boolean bedrock) {
        return Component.join(JoinConfiguration.newlines(), values.stream().map(line -> render(line, placeholders, bedrock)).toList());
    }

    private Component render(String line, Map<String, String> placeholders, boolean bedrock) {
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            line = line.replace(entry.getKey(), entry.getValue());
        }
        if (bedrock) return text.bedrock(line.equals(title) ? fallback : line, clients.usesFixedIcons());
        if (line.contains("🪙") && text.hasIcon(":last:cash:")) line = line.replace("🪙", ":last:cash:");
        return line.equals(title) ? text.logo(line, fallback) : text.render(line);
    }

    private static String gradient(String value) {
        StringBuilder output = new StringBuilder();
        for (int index = 0; index < value.length(); index++) {
            double ratio = index / (double) Math.max(1, value.length() - 1);
            int red = (int) Math.round(0xC0 + (0x93 - 0xC0) * ratio);
            int green = (int) Math.round(0x84 + (0x33 - 0x84) * ratio);
            int blue = (int) Math.round(0xFC + (0xEA - 0xFC) * ratio);
            output.append(String.format(Locale.ROOT, "&#%02x%02x%02x", red, green, blue)).append(value.charAt(index));
        }
        return output.toString();
    }

    private record PlayerBoard(Scoreboard board, Objective objective, Scoreboard previous, boolean bedrock) {}
    private record PlayerRank(Player player, String group, boolean bedrock) {}
    private record RankTeam(Component javaPrefix, Component bedrockPrefix, Component suffix, NamedTextColor color, Set<String> players) {}
}
