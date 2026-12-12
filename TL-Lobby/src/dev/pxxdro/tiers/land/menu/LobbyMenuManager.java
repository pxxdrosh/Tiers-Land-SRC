package dev.pxxdro.tiers.land.menu;

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import dev.pxxdro.tiers.land.board.ScoreboardManager;
import dev.pxxdro.tiers.land.config.LobbyConfig;
import dev.pxxdro.tiers.land.data.LobbyPlayerManager;
import dev.pxxdro.tiers.land.rp.RPEngineHook;
import dev.pxxdro.tiers.land.tab.TabManager;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

public final class LobbyMenuManager {

    public enum MenuType {
        MODES,
        PROFILE,
        LANGUAGE,
        COSMETICS,
        LOBBY_COSMETICS,
        RANK_COLOR,
        PARTY
    }

    public static final class LobbyMenuHolder implements InventoryHolder {
        private final MenuType type;
        private Inventory inventory;

        public LobbyMenuHolder(MenuType type) {
            this.type = type;
        }

        public MenuType getType() {
            return type;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        public void setInventory(Inventory inventory) {
            this.inventory = inventory;
        }
    }

    private final JavaPlugin plugin;
    private final LobbyConfig config;
    private final RPEngineHook rpHook;
    private final LobbyPlayerManager playerManager;
    private final TabManager tabManager;
    private final ScoreboardManager scoreboardManager;
    private final NamespacedKey actionKey;

    public LobbyMenuManager(
            JavaPlugin plugin,
            LobbyConfig config,
            RPEngineHook rpHook,
            LobbyPlayerManager playerManager,
            TabManager tabManager,
            ScoreboardManager scoreboardManager
    ) {
        this.plugin = plugin;
        this.config = config;
        this.rpHook = rpHook;
        this.playerManager = playerManager;
        this.tabManager = tabManager;
        this.scoreboardManager = scoreboardManager;
        this.actionKey = new NamespacedKey(plugin, "lobby_action");
    }

    public void giveHotbarItems(Player player) {
        if (!config.isHotbarEnabled()) {
            return;
        }
        if (config.isHotbarClearOnJoin()) {
            player.getInventory().clear();
        }
        boolean en = playerManager.get(player).isEnglish();
        var cfg = config.raw();
        placeHotbarItem(player, "hotbar.selector", "open_modes", null,
                en ? "&aSelect Mode" : null, en ? List.of("&7Right-click to open.") : null);
        placeHotbarItem(player, "hotbar.party", "open_party", null,
                en ? "&aParty & Events" : null, en ? List.of("&7Right-click to open.") : null);
        placeHotbarItem(player, "hotbar.cosmetics", "open_cosmetics", cfg.getString("hotbar.cosmetics.rpengine-item"),
                en ? "&aCosmetics" : "&aCosméticos", en ? List.of("&7Right-click to open.") : null);
        placeHotbarItem(player, "hotbar.profile", "open_profile", null,
                en ? "&aProfile" : "&aPerfil", en ? List.of("&7Right-click to open.") : null);
        player.updateInventory();
    }

    public String getAction(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(actionKey, PersistentDataType.STRING);
    }

    public void handleHotbarAction(Player player, String action) {
        if (action == null) {
            return;
        }
        switch (action) {
            case "open_modes" -> openModesMenu(player);
            case "open_party" -> openPartyMenu(player);
            case "open_cosmetics" -> openCosmeticsMenu(player);
            case "open_profile" -> openProfileMenu(player);
        }
    }

    public void handleMenuClick(Player player, MenuType type, int slot, ItemStack clicked) {
        String action = getAction(clicked);
        if (slot == 0) {
            if ("back_cosmetics".equals(action)) {
                openCosmeticsMenu(player);
            } else if ("back_profile".equals(action)) {
                openProfileMenu(player);
            } else {
                player.closeInventory();
            }
            return;
        }
        if (action == null) {
            return;
        }
        boolean en = playerManager.get(player).isEnglish();
        if (type == MenuType.MODES && action.startsWith("connect:")) {
            String server = action.substring("connect:".length());
            connectToServer(player, server);
        } else if (type == MenuType.PROFILE && "open_language".equals(action)) {
            openLanguageMenu(player);
        } else if (type == MenuType.LANGUAGE && action.startsWith("set_lang:")) {
            String lang = action.substring("set_lang:".length());
            playerManager.get(player).setLanguage(lang);
            playerManager.saveAsync(player);
            giveHotbarItems(player);
            tabManager.update(player);
            scoreboardManager.update(player);
            openLanguageMenu(player);
        } else if (type == MenuType.COSMETICS) {
            if ("open_lobby_cosmetics".equals(action)) {
                openLobbyCosmeticsMenu(player);
            } else if ("open_rank_color".equals(action)) {
                openRankColorMenu(player);
            }
        } else if (type == MenuType.RANK_COLOR && action.startsWith("set_rank_color:")) {
            LobbyConfig.RankEntry rank = tabManager.resolveRank(player);
            if ("membro".equalsIgnoreCase(rank.id())) {
                player.sendMessage(rpHook.toComponent(en
                        ? "&cYou need a rank (VIP+) to pick rank colors!"
                        : "&cVocê precisa de um cargo (VIP+) para escolher a cor do rank!"));
                return;
            }
            String colorKey = action.substring("set_rank_color:".length());
            playerManager.get(player).setRankColor("default".equals(colorKey) ? "" : colorKey);
            playerManager.saveAsync(player);
            tabManager.update(player);
            scoreboardManager.update(player);
            openRankColorMenu(player);
        }
    }

    public void openModesMenu(Player player) {
        boolean en = playerManager.get(player).isEnglish();
        LobbyMenuHolder holder = new LobbyMenuHolder(MenuType.MODES);
        Component title = rpHook.screenTitle(config.getModesScreenIcon(), en ? "&8Select Mode" : config.getModesFallbackTitle());
        Inventory inv = Bukkit.createInventory(holder, 54, title);
        holder.setInventory(inv);

        inv.setItem(0, makeInvisibleActionItem(en ? "&cClose" : "&cFechar", List.of(en ? "&7Click to close." : "&7Clique para fechar."), "close"));

        ItemStack smpEmpty = makeInvisibleFromConfig(en, "menus.modes.smp", "&a&lSMP",
                List.of(en ? "&eClick to join SMP" : "&eClique para entrar no SMP"), "connect:" + config.getSmpServer());
        for (int s : new int[]{10, 11, 12, 19, 20, 21}) {
            inv.setItem(s, smpEmpty);
        }

        ItemStack practiceEmpty = makeInvisibleFromConfig(en, "menus.modes.practice", "&d&lPRACTICE",
                List.of(en ? "&eClick to join Practice" : "&eClique para entrar no Practice"), "connect:" + config.getPracticeServer());
        for (int s : new int[]{14, 15, 16, 23, 24, 25}) {
            inv.setItem(s, practiceEmpty);
        }

        ItemStack brEmpty = makeInvisibleFromConfig(en, "menus.modes.battle-royale", "&6&lBATTLE ROYALE",
                List.of(en ? "&eClick to join Battle Royale" : "&eClique para entrar no Battle Royale"), "connect:" + config.getBattleRoyaleServer());
        for (int s : new int[]{39, 40, 41, 48, 49, 50}) {
            inv.setItem(s, brEmpty);
        }

        player.openInventory(inv);
    }

    public void openProfileMenu(Player player) {
        boolean en = playerManager.get(player).isEnglish();
        LobbyMenuHolder holder = new LobbyMenuHolder(MenuType.PROFILE);
        Component title = rpHook.screenTitle(config.getProfileScreenIcon(), en ? "&8Profile" : config.getProfileFallbackTitle());
        Inventory inv = Bukkit.createInventory(holder, 27, title);
        holder.setInventory(inv);

        inv.setItem(0, makeInvisibleActionItem(en ? "&cClose" : "&cFechar", List.of(en ? "&7Click to close." : "&7Clique para fechar."), "close"));

        LobbyPlayerManager.PlayerData data = playerManager.get(player);
        LobbyConfig.RankEntry rank = tabManager.resolveRank(player);
        String rankLabel = rank.fallbackPrefix() != null && !rank.fallbackPrefix().isBlank()
                ? rank.fallbackPrefix().trim()
                : rank.nameColor() + (en ? "MEMBER" : "MEMBRO");

        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        if (meta != null) {
            meta.setOwningPlayer(player);
            meta.displayName(rpHook.toItemComponent("&d&l" + player.getName()));
            List<Component> lore = List.of(
                    rpHook.toItemComponent((en ? "&7Rank: " : "&7Cargo: ") + rankLabel),
                    rpHook.toItemComponent((en ? "&7Level: &d" : "&7Nível: &d") + data.getLevel()),
                    rpHook.toItemComponent("&7Coins: &e" + data.getCoins()),
                    rpHook.toItemComponent((en ? "&7First join: &f" : "&7Primeira entrada: &f") + data.getFirstJoin())
            );
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            head.setItemMeta(meta);
        }
        inv.setItem(11, head);

        String flagId = en ? "last:flag_us" : "last:flag_br";
        Material fallbackMat = en ? Material.LIGHT_BLUE_WOOL : Material.LIME_WOOL;
        ItemStack langItem = makeCustomOrFallbackItem(
                flagId,
                fallbackMat,
                en ? "&bLanguage: &fEnglish (US)" : "&aIdioma: &fPortuguês (BR)",
                List.of(
                        en ? "&7Current: &bEnglish (US)" : "&7Atual: &aPortuguês (BR)",
                        "",
                        en ? "&eClick to change language" : "&eClique para trocar o idioma"
                ),
                "open_language"
        );
        inv.setItem(15, langItem);
        player.openInventory(inv);
    }

    public void openLanguageMenu(Player player) {
        boolean en = playerManager.get(player).isEnglish();
        LobbyMenuHolder holder = new LobbyMenuHolder(MenuType.LANGUAGE);
        Inventory inv = Bukkit.createInventory(holder, 27, rpHook.toItemComponent(en ? "&8Select Language" : "&8Selecionar Idioma"));
        holder.setInventory(inv);

        inv.setItem(0, makeActionItem(Material.ARROW, en ? "&cBack" : "&cVoltar", List.of(en ? "&7Back to Profile" : "&7Voltar ao Perfil"), "back_profile"));

        inv.setItem(11, makeCustomOrFallbackItem(
                "last:flag_br",
                Material.LIME_WOOL,
                "&a&lPortuguês (BR)",
                !en ? List.of("&7Idioma: &aPortuguês (Brasil)", "", "&a✔ Selecionado")
                        : List.of("&7Language: &aPortuguese (Brazil)", "", "&eClick to select"),
                "set_lang:PT"
        ));

        inv.setItem(15, makeCustomOrFallbackItem(
                "last:flag_us",
                Material.LIGHT_BLUE_WOOL,
                "&b&lEnglish (US)",
                en ? List.of("&7Language: &bEnglish (US)", "", "&a✔ Selected")
                        : List.of("&7Idioma: &bInglês (EUA)", "", "&eClique para selecionar"),
                "set_lang:EN"
        ));

        player.openInventory(inv);
    }

    public void openCosmeticsMenu(Player player) {
        boolean en = playerManager.get(player).isEnglish();
        LobbyMenuHolder holder = new LobbyMenuHolder(MenuType.COSMETICS);
        Component title = rpHook.screenTitle(config.getCosmeticsScreenIcon(), en ? "&8Cosmetics" : config.getCosmeticsFallbackTitle());
        Inventory inv = Bukkit.createInventory(holder, 45, title);
        holder.setInventory(inv);

        inv.setItem(0, makeInvisibleActionItem(en ? "&cClose" : "&cFechar", List.of(en ? "&7Click to close." : "&7Clique para fechar."), "close"));
        inv.setItem(8, makeInvisibleActionItem(en ? "&dCosmetics" : "&dCosméticos", List.of(en ? "&7Customize your lobby & rank color!" : "&7Personalize seu lobby e a cor do seu cargo!"), "info"));

        ItemStack lobbyBtn = makeInvisibleActionItem("&d&lLOBBY", List.of(en ? "&7Particles, hats and lobby effects." : "&7Partículas, chapéus e efeitos no lobby.", "", en ? "&aClick to open" : "&aClique para abrir"), "open_lobby_cosmetics");
        for (int s : new int[]{12, 13, 14, 21, 22, 23}) {
            inv.setItem(s, lobbyBtn);
        }

        ItemStack rankColorBtn = makeInvisibleActionItem("&d&lRANK COLOR", List.of(en ? "&7Change your tag and name color!" : "&7Altere a cor da sua tag e do seu nick!", "", en ? "&aClick to open" : "&aClique para abrir"), "open_rank_color");
        for (int s : new int[]{29, 30, 31, 32, 33}) {
            inv.setItem(s, rankColorBtn);
        }

        player.openInventory(inv);
    }

    public void openLobbyCosmeticsMenu(Player player) {
        boolean en = playerManager.get(player).isEnglish();
        LobbyMenuHolder holder = new LobbyMenuHolder(MenuType.LOBBY_COSMETICS);
        Inventory inv = Bukkit.createInventory(holder, 27, rpHook.toItemComponent(en ? "&8Lobby Cosmetics" : "&8Cosméticos do Lobby"));
        holder.setInventory(inv);

        inv.setItem(0, makeActionItem(Material.ARROW, en ? "&cBack" : "&cVoltar", List.of(en ? "&7Back to Cosmetics" : "&7Voltar para Cosméticos"), "back_cosmetics"));
        inv.setItem(11, makeActionItem(Material.BLAZE_POWDER, en ? "&dParticles" : "&dPartículas", List.of(en ? "&7Coming soon!" : "&7Em breve!"), "cosmetic_particles"));
        inv.setItem(13, makeActionItem(Material.CARVED_PUMPKIN, en ? "&dHats" : "&dChapéus", List.of(en ? "&7Coming soon!" : "&7Em breve!"), "cosmetic_hats"));
        inv.setItem(15, makeActionItem(Material.FIREWORK_ROCKET, en ? "&dJoin Effects" : "&dEfeitos de Entrada", List.of(en ? "&7Coming soon!" : "&7Em breve!"), "cosmetic_join"));

        player.openInventory(inv);
    }

    public void openRankColorMenu(Player player) {
        boolean en = playerManager.get(player).isEnglish();
        LobbyMenuHolder holder = new LobbyMenuHolder(MenuType.RANK_COLOR);
        Component title = rpHook.screenTitle(":last:menu_rank_color_bg:", "&8Rank Color");
        Inventory inv = Bukkit.createInventory(holder, 45, title);
        holder.setInventory(inv);

        inv.setItem(0, makeInvisibleActionItem(en ? "&cBack" : "&cVoltar", List.of(en ? "&7Back to Cosmetics" : "&7Voltar para Cosméticos"), "back_cosmetics"));

        LobbyConfig.RankEntry rank = tabManager.resolveRank(player);
        boolean isMember = "membro".equalsIgnoreCase(rank.id());
        String current = playerManager.get(player).getRankColor();
        String previewRankId = isMember ? "vip" : rank.id().toLowerCase();

        record ColorOpt(int slot, String key, String ptLabel, String enLabel, Material mat, String hex) {}
        List<ColorOpt> opts = List.of(
                new ColorOpt(10, "default", "Padrão", "Default", Material.GRAY_DYE, rank.nameColor()),
                new ColorOpt(11, "red", "Vermelho", "Red", Material.RED_DYE, "&c"),
                new ColorOpt(12, "orange", "Laranja", "Orange", Material.ORANGE_DYE, "&6"),
                new ColorOpt(13, "yellow", "Amarelo", "Yellow", Material.YELLOW_DYE, "&e"),
                new ColorOpt(14, "green", "Verde", "Green", Material.LIME_DYE, "&a"),
                new ColorOpt(15, "aqua", "Ciano", "Aqua", Material.CYAN_DYE, "&b"),
                new ColorOpt(16, "blue", "Azul", "Blue", Material.BLUE_DYE, "&9"),
                new ColorOpt(20, "purple", "Roxo", "Purple", Material.PURPLE_DYE, "&d"),
                new ColorOpt(22, "pink", "Rosa", "Pink", Material.PINK_DYE, "&#FF55AA"),
                new ColorOpt(24, "rainbow", "Rainbow", "Rainbow", Material.NETHER_STAR, "&#FF55FF")
        );

        for (ColorOpt opt : opts) {
            String tagToken = "default".equals(opt.key())
                    ? ":last:" + previewRankId + ":"
                    : ":last:" + previewRankId + "_" + opt.key() + ":";
            String badge = rpHook.hasIcon(tagToken) ? tagToken + " " : "";
            boolean selected = ("default".equals(opt.key()) && current.isEmpty()) || opt.key().equals(current);

            List<String> lore = new ArrayList<>();
            lore.add((en ? "&7Color: " : "&7Cor: ") + opt.hex() + (en ? opt.enLabel() : opt.ptLabel()));
            if (isMember) {
                lore.add("");
                lore.add(en ? "&cYou need VIP+ to use!" : "&cVocê precisa de VIP+ para usar!");
            } else if (selected) {
                lore.add("");
                lore.add(en ? "&a✔ Selected" : "&a✔ Selecionado");
            } else {
                lore.add("");
                lore.add(en ? "&eClick to equip" : "&eClique para equipar");
            }
            inv.setItem(opt.slot(), makeActionItem(opt.mat(), badge + opt.hex() + player.getName(), lore, "set_rank_color:" + opt.key()));
        }

        player.openInventory(inv);
    }

    public void openPartyMenu(Player player) {
        boolean en = playerManager.get(player).isEnglish();
        LobbyMenuHolder holder = new LobbyMenuHolder(MenuType.PARTY);
        Inventory inv = Bukkit.createInventory(holder, 27, rpHook.toItemComponent(en ? "&8Party & Events" : "&8Party e Eventos"));
        holder.setInventory(inv);

        inv.setItem(0, makeActionItem(Material.BARRIER, en ? "&cClose" : "&cFechar", List.of(en ? "&7Click to close." : "&7Clique para fechar."), "close"));
        inv.setItem(11, makeActionItem(Material.CAKE, en ? "&aCreate Party" : "&aCriar Party", List.of(en ? "&7Coming soon!" : "&7Em breve!"), "party_create"));
        inv.setItem(15, makeActionItem(Material.NETHER_STAR, en ? "&dEvents" : "&dEventos", List.of(en ? "&7No active events right now." : "&7Nenhum evento ativo no momento."), "party_events"));

        player.openInventory(inv);
    }

    private void connectToServer(Player player, String server) {
        player.closeInventory();
        if (server == null || server.isBlank()) {
            return;
        }
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeUTF("Connect");
        out.writeUTF(server);
        player.sendPluginMessage(plugin, "BungeeCord", out.toByteArray());
    }

    private void placeHotbarItem(Player player, String path, String action, String rpEngineItem, String nameOverride, List<String> loreOverride) {
        var cfg = config.raw();
        int slot = cfg.getInt(path + ".slot", 0);
        String matName = cfg.getString(path + ".material", "STONE");
        String name = nameOverride != null ? nameOverride : cfg.getString(path + ".name", "&fItem");
        List<String> loreRaw = loreOverride != null ? loreOverride : cfg.getStringList(path + ".lore");

        ItemStack stack = rpHook.createItem(rpEngineItem).orElseGet(() -> {
            Material mat = Material.matchMaterial(matName);
            return new ItemStack(mat != null ? mat : Material.STONE);
        });

        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            if (meta instanceof SkullMeta skull) {
                skull.setOwningPlayer(player);
            }
            meta.displayName(rpHook.toItemComponent(name));
            List<Component> lore = new ArrayList<>(loreRaw.size());
            for (String line : loreRaw) {
                lore.add(rpHook.toItemComponent(line));
            }
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
            meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
            stack.setItemMeta(meta);
        }

        player.getInventory().setItem(slot, stack);
    }

    private ItemStack makeCustomOrFallbackItem(String rpItemId, Material fallbackMat, String name, List<String> loreRaw, String action) {
        ItemStack stack = rpHook.createItem(rpItemId).orElseGet(() -> new ItemStack(fallbackMat));
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(rpHook.toItemComponent(name));
            List<Component> lore = new ArrayList<>(loreRaw.size());
            for (String line : loreRaw) {
                lore.add(rpHook.toItemComponent(line));
            }
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
            meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private ItemStack makeConfigMenuItem(String path, String action) {
        var cfg = config.raw();
        String matName = cfg.getString(path + ".material", "STONE");
        Material mat = Material.matchMaterial(matName);
        String name = cfg.getString(path + ".name", "&fModo");
        List<String> lore = cfg.getStringList(path + ".lore");
        return makeActionItem(mat != null ? mat : Material.STONE, name, lore, action);
    }

    private ItemStack makeInvisibleFromConfig(boolean en, String path, String defaultName, List<String> defaultLore, String action) {
        var cfg = config.raw();
        String name = cfg.getString(path + ".name", defaultName);
        List<String> lore = en ? defaultLore : cfg.getStringList(path + ".lore");
        if (lore.isEmpty()) {
            lore = defaultLore;
        }
        return makeInvisibleActionItem(name, lore, action);
    }

    private ItemStack makeInvisibleActionItem(String name, List<String> loreRaw, String action) {
        ItemStack stack = rpHook.createItem("last:vazio").orElseGet(() -> new ItemStack(Material.LIGHT_GRAY_STAINED_GLASS_PANE));
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(rpHook.toItemComponent(name));
            List<Component> lore = new ArrayList<>(loreRaw.size());
            for (String line : loreRaw) {
                lore.add(rpHook.toItemComponent(line));
            }
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
            meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private ItemStack makeActionItem(Material mat, String name, List<String> loreRaw, String action) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(rpHook.toItemComponent(name));
            List<Component> lore = new ArrayList<>(loreRaw.size());
            for (String line : loreRaw) {
                lore.add(rpHook.toItemComponent(line));
            }
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
            meta.getPersistentDataContainer().set(actionKey, PersistentDataType.STRING, action);
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
