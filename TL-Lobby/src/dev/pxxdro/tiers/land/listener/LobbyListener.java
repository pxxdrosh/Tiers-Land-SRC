package dev.pxxdro.tiers.land.listener;

import dev.pxxdro.tiers.land.board.ScoreboardManager;
import dev.pxxdro.tiers.land.config.LobbyConfig;
import dev.pxxdro.tiers.land.data.LobbyPlayerManager;
import dev.pxxdro.tiers.land.menu.LobbyMenuManager;
import dev.pxxdro.tiers.land.rp.RPEngineHook;
import dev.pxxdro.tiers.land.tab.TabManager;
import dev.pxxdro.tiers.land.ui.WelcomeAndBarManager;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.weather.ThunderChangeEvent;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class LobbyListener implements Listener {

    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private final Map<UUID, Long> slimeCooldowns = new ConcurrentHashMap<>();

    private final LobbyConfig config;
    private final RPEngineHook rpHook;
    private final LobbyPlayerManager playerManager;
    private final ScoreboardManager scoreboardManager;
    private final TabManager tabManager;
    private final WelcomeAndBarManager welcomeAndBarManager;
    private final LobbyMenuManager menuManager;

    public LobbyListener(
            LobbyConfig config,
            RPEngineHook rpHook,
            LobbyPlayerManager playerManager,
            ScoreboardManager scoreboardManager,
            TabManager tabManager,
            WelcomeAndBarManager welcomeAndBarManager,
            LobbyMenuManager menuManager
    ) {
        this.config = config;
        this.rpHook = rpHook;
        this.playerManager = playerManager;
        this.scoreboardManager = scoreboardManager;
        this.tabManager = tabManager;
        this.welcomeAndBarManager = welcomeAndBarManager;
        this.menuManager = menuManager;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent event) {
        event.joinMessage(null);
        Player player = event.getPlayer();

        if (config.isTeleportOnJoin() && config.getSpawnLocation() != null) {
            player.teleport(config.getSpawnLocation());
        }

        player.setFoodLevel(20);
        player.setSaturation(20f);

        menuManager.giveHotbarItems(player);
        welcomeAndBarManager.showOnJoin(player);

        playerManager.loadAsync(player, () -> {
            if (player.isOnline()) {
                LobbyConfig.RankEntry rank = tabManager.resolveRank(player);
                if (!"membro".equalsIgnoreCase(rank.id())) {
                    String prefix = tabManager.resolveRankPrefix(rank, player);
                    String nameColor = tabManager.resolveNameColor(rank, player);
                    Component ptMsg = rpHook.toComponent(prefix + nameColor + player.getName() + " &eentrou no lobby!");
                    Component enMsg = rpHook.toComponent(prefix + nameColor + player.getName() + " &ejoined the lobby!");
                    for (Player online : Bukkit.getOnlinePlayers()) {
                        online.sendMessage(playerManager.get(online).isEnglish() ? enMsg : ptMsg);
                    }
                }
                menuManager.giveHotbarItems(player);
                scoreboardManager.update(player);
                tabManager.update(player);
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        event.quitMessage(null);
        Player player = event.getPlayer();
        welcomeAndBarManager.removeBossBar(player);
        scoreboardManager.remove(player);
        playerManager.unload(player);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!config.isChatEnabled()) {
            return;
        }
        Player sender = event.getPlayer();
        LobbyConfig.RankEntry rank = tabManager.resolveRank(sender);
        String prefix = tabManager.resolveRankPrefix(rank, sender);
        String nameColor = tabManager.resolveNameColor(rank, sender);
        String rawFormat = config.getChatFormat()
                .replace("%prefix%", prefix)
                .replace("%name_color%", nameColor)
                .replace("%player%", sender.getName());

        String[] parts = rawFormat.split("%message%", 2);
        Component beforeMsg = rpHook.toComponent(parts[0]);
        Component afterMsg = parts.length > 1 && !parts[1].isEmpty() ? rpHook.toComponent(parts[1]) : Component.empty();

        event.renderer((source, sourceDisplayName, message, viewer) -> {
            Component renderedMsg = message;
            if (source.hasPermission("tllobby.chat.color")) {
                renderedMsg = rpHook.toComponent(PLAIN.serialize(message));
            }
            return beforeMsg.append(renderedMsg).append(afterMsg);
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (config.isProtectWorld() && !event.getPlayer().hasPermission("tllobby.build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (config.isProtectWorld() && !event.getPlayer().hasPermission("tllobby.build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (config.isProtectWorld() && !event.getPlayer().hasPermission("tllobby.build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (config.isProtectWorld() && event.getEntity() instanceof Player player && !player.hasPermission("tllobby.build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() == EquipmentSlot.HAND
                && (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK
                || event.getAction() == Action.LEFT_CLICK_AIR || event.getAction() == Action.LEFT_CLICK_BLOCK)) {
            String action = menuManager.getAction(event.getItem());
            if (action != null) {
                event.setCancelled(true);
                menuManager.handleHotbarAction(event.getPlayer(), action);
                return;
            }
        }
        if (!config.isProtectWorld() || event.getPlayer().hasPermission("tllobby.build")) {
            return;
        }
        if (event.getAction() == Action.PHYSICAL) {
            event.setCancelled(true);
        } else if (event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
            if (event.getClickedBlock().getType().isInteractable()) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getInventory().getHolder() instanceof LobbyMenuManager.LobbyMenuHolder holder) {
            event.setCancelled(true);
            if (event.getClickedInventory() == event.getView().getTopInventory()) {
                menuManager.handleMenuClick(player, holder.getType(), event.getSlot(), event.getCurrentItem());
            }
            return;
        }
        if (config.isProtectWorld() && !player.hasPermission("tllobby.build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        if (config.isProtectWorld() && !event.getPlayer().hasPermission("tllobby.build")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (config.isDisableDamage() && event.getEntity() instanceof Player) {
            event.setCancelled(true);
        } else if (config.isProtectWorld() && !(event.getEntity() instanceof Player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent event) {
        if (config.isDisableHunger() && event.getEntity() instanceof Player player) {
            event.setCancelled(true);
            player.setFoodLevel(20);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        if (config.isProtectWorld()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (config.isProtectWorld()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBurn(BlockBurnEvent event) {
        if (config.isProtectWorld()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockIgnite(BlockIgniteEvent event) {
        if (config.isProtectWorld() && (event.getPlayer() == null || !event.getPlayer().hasPermission("tllobby.build"))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockSpread(BlockSpreadEvent event) {
        if (config.isProtectWorld()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onLeavesDecay(LeavesDecayEvent event) {
        if (config.isProtectWorld()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (config.isDisableMobs() && event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onWeatherChange(WeatherChangeEvent event) {
        if (config.isDisableWeather() && event.toWeatherState()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onThunderChange(ThunderChangeEvent event) {
        if (config.isDisableWeather() && event.toThunderState()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location to = event.getTo();
        Player player = event.getPlayer();
        if (to.getY() < config.getVoidY() && config.getSpawnLocation() != null) {
            player.teleport(config.getSpawnLocation());
            return;
        }
        if (config.isSlimePadEnabled()
                && (to.getBlock().getRelative(0, -1, 0).getType() == Material.SLIME_BLOCK
                || to.getBlock().getType() == Material.SLIME_BLOCK)) {
            long now = System.currentTimeMillis();
            long last = slimeCooldowns.getOrDefault(player.getUniqueId(), 0L);
            if (now - last >= 500L) {
                slimeCooldowns.put(player.getUniqueId(), now);
                Vector dir = player.getLocation().getDirection().setY(0);
                if (dir.lengthSquared() < 0.001) {
                    dir = new Vector(0, 0, 1);
                } else {
                    dir.normalize();
                }
                dir.multiply(config.getSlimePadHorizontal()).setY(config.getSlimePadVertical());
                player.setVelocity(dir);
                player.playSound(player.getLocation(), Sound.ENTITY_SLIME_JUMP, 1.0f, 1.2f);
            }
        }
    }
}
