package dev.pxxdro.tiers.semi;

import dev.pxxdro.tiers.semi.chat.ChannelChat;
import dev.pxxdro.tiers.semi.display.PlayerDisplay;
import dev.pxxdro.tiers.semi.display.Playtime;
import dev.pxxdro.tiers.semi.display.Tags;
import dev.pxxdro.tiers.semi.events.Airdrops;
import dev.pxxdro.tiers.semi.events.EventTime;
import dev.pxxdro.tiers.semi.events.Koth;
import dev.pxxdro.tiers.semi.guild.GuildCommands;
import dev.pxxdro.tiers.semi.guild.Guilds;
import dev.pxxdro.tiers.semi.pvp.Combat;
import dev.pxxdro.tiers.semi.pvp.PvpLedger;
import dev.pxxdro.tiers.semi.pvp.SemiCommands;
import dev.pxxdro.tiers.semi.pvp.Trades;
import dev.pxxdro.tiers.semi.rp.PackText;
import dev.pxxdro.tiers.semi.rp.BedrockClients;
import dev.pxxdro.tiers.semi.survival.CommandPolicy;
import dev.pxxdro.tiers.semi.survival.DeathReturns;
import dev.pxxdro.tiers.semi.survival.Perks;
import dev.pxxdro.tiers.semi.survival.SpawnProtection;
import dev.pxxdro.tiers.semi.survival.Survival;
import dev.pxxdro.tiers.semi.survival.SurvivalNpcs;
import dev.pxxdro.tiers.semi.survival.Timber;
import dev.pxxdro.tiers.semi.teleport.RandomTeleport;
import dev.pxxdro.tiers.semi.teleport.SafeSurface;
import dev.pxxdro.tiers.semi.teleport.TeleportRequests;
import dev.pxxdro.tiers.semi.teleport.WarmupTeleports;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.logging.Level;

public final class TLSemiAnarquia extends JavaPlugin {
    private BukkitTask displayTask;
    private BukkitTask eventsTask;
    private BukkitTask teleportTask;
    private PlayerDisplay display;
    private PvpLedger ledger;
    private Guilds guilds;
    private Airdrops airdrops;
    private Koth koth;
    private SurvivalNpcs npcs;
    private long nextSave;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            ledger = new PvpLedger(this);
            guilds = new Guilds(this);
        } catch (IOException | InvalidConfigurationException | SQLException | IllegalArgumentException | LinkageError error) {
            getLogger().log(Level.SEVERE, "Não foi possível carregar os dados PvP ou de guildas do Semi-Anarquia.", error);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getServer().getOnlinePlayers().forEach(ledger::remember);
        PackText text = new PackText(getServer().getPluginManager());
        BedrockClients bedrock = new BedrockClients(this);
        Tags tags = new Tags(getConfig(), text);
        ChannelChat chat = new ChannelChat(this, text, tags, guilds, bedrock);
        Combat combat = new Combat(this, text, ledger, guilds, bedrock);
        WarmupTeleports teleports = new WarmupTeleports(this, text, combat);
        TeleportRequests tpa = getConfig().getBoolean("teleport.tpa.enabled", true) ? new TeleportRequests(this, text, teleports) : null;
        SafeSurface surface = new SafeSurface(this);
        npcs = new SurvivalNpcs(this, text, combat, surface, tags);
        display = new PlayerDisplay(this, text, tags, new Playtime(this), ledger, guilds, bedrock,
                new NamespacedKey(this, "hide-scoreboard"), npcs::displayedOnline);
        RandomTeleport rtp = new RandomTeleport(this, text, combat, surface, teleports);
        Survival survival = new Survival(this, text, teleports);
        DeathReturns returns = new DeathReturns(this, text, teleports);
        Trades trades = new Trades(text, ledger, teleports);
        airdrops = new Airdrops(this, text, ledger, combat, surface);
        koth = new Koth(this, text, ledger, combat);

        getServer().getPluginManager().registerEvents(display, this);
        getServer().getPluginManager().registerEvents(chat, this);
        getServer().getPluginManager().registerEvents(combat, this);
        getServer().getPluginManager().registerEvents(airdrops, this);
        getServer().getPluginManager().registerEvents(survival, this);
        getServer().getPluginManager().registerEvents(returns, this);
        getServer().getPluginManager().registerEvents(new SpawnProtection(this, rtp, surface), this);
        getServer().getPluginManager().registerEvents(npcs, this);
        getServer().getPluginManager().registerEvents(new CommandPolicy(getConfig(), text), this);
        getServer().getPluginManager().registerEvents(teleports, this);
        if (tpa != null) getServer().getPluginManager().registerEvents(tpa, this);
        getServer().getPluginManager().registerEvents(trades, this);
        getServer().getPluginManager().registerEvents(new Timber(this), this);
        registerCommand("rtp", "Teleporta para um lugar aleatório no mundo world.", rtp);
        registerCommand("back", "Retorna uma vez ao local da última morte.", returns);
        registerCommand("xd", "Ativa ou desativa os NPCs do Semi-Anarquia.", npcs);
        registerCommand("score", "Mostra ou esconde sua scoreboard.", (source, args) -> {
            var sender = source.getSender();
            if (!(sender instanceof Player player)) sender.sendMessage("Use /score dentro do jogo.");
            else if (args.length != 0) player.sendMessage(text.legacy("&7Use /score."));
            else display.toggleSidebar(player);
        });
        chat.registerCommands();
        new SemiCommands(text, ledger, combat, airdrops, koth).register(this);
        new GuildCommands(guilds, text, ledger, teleports).register(this);
        survival.register(this);
        Perks.register(this, text, guilds);
        registerCommand("troca", "Negocia itens por créditos com outro jogador.", trades);

        long interval = Math.max(1, getConfig().getLong("general.update-interval-ticks", 20));
        display.update();
        displayTask = getServer().getScheduler().runTaskTimer(this, display::update, interval, interval);
        teleportTask = getServer().getScheduler().runTaskTimer(this, teleports::tick, 4, 4);
        nextSave = EventTime.now() + 30;
        eventsTask = getServer().getScheduler().runTaskTimer(this, () -> {
            long now = EventTime.now();
            combat.tick();
            koth.tick(now);
            airdrops.tick(now);
            if (now >= nextSave) {
                ledger.save();
                long epoch = Instant.now().getEpochSecond();
                guilds.prune(epoch);
                guilds.save();
                trades.prune(epoch);
                if (tpa != null) tpa.prune();
                nextSave = now + 30;
            }
        }, 20, 20);
    }

    @Override
    public void onDisable() {
        if (displayTask != null) displayTask.cancel();
        if (eventsTask != null) eventsTask.cancel();
        if (teleportTask != null) teleportTask.cancel();
        if (npcs != null) npcs.close();
        if (airdrops != null) airdrops.stop(null);
        if (koth != null) koth.stop(null);
        if (display != null) display.close();
        if (ledger != null) ledger.close();
        if (guilds != null) guilds.save();
    }
}
