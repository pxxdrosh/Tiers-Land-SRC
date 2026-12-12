package dev.pxxdro.tiers.semi.survival;

import dev.pxxdro.tiers.semi.rp.PackText;
import dev.pxxdro.tiers.semi.rp.BedrockClients;
import dev.pxxdro.tiers.semi.teleport.BaseLocation;
import dev.pxxdro.tiers.semi.teleport.WarmupTeleports;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Team;

import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class DeathReturns implements Listener, BasicCommand {
    private final PackText text;
    private final WarmupTeleports teleports;
    private final NamespacedKey lastDeath;
    private final Map<UUID, String> sessionDeaths = new HashMap<>();

    public DeathReturns(JavaPlugin plugin, PackText text, WarmupTeleports teleports) {
        this.text = text;
        this.teleports = teleports;
        lastDeath = new NamespacedKey(plugin, "last_death");
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        if (!(source.getSender() instanceof Player player)) {
            source.getSender().sendMessage(text.legacy("&cApenas jogadores podem usar /back."));
            return;
        }
        if (args.length != 0) {
            player.sendMessage(text.legacy("&cUse /back para voltar à sua última morte."));
            return;
        }
        String saved = savedDeath(player);
        if (saved == null) {
            player.sendMessage(text.legacy("&cVocê não tem um local de morte disponível."));
            return;
        }
        BaseLocation base;
        try {
            base = BaseLocation.decode(saved);
        } catch (IllegalArgumentException error) {
            player.sendMessage(text.legacy("&cO local da última morte está inválido."));
            return;
        }
        teleports.request(player, "o local da última morte", () -> saved.equals(savedDeath(player)),
                (active, result) -> findReturn(base.resolve(), active, result), () -> {
                    sessionDeaths.remove(player.getUniqueId());
                    player.getPersistentDataContainer().remove(lastDeath);
                });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void remember(PlayerDeathEvent event) {
        Player player = event.getEntity();
        String encoded = BaseLocation.from(player.getLocation()).encode();
        sessionDeaths.put(player.getUniqueId(), encoded);
        player.getPersistentDataContainer().set(lastDeath, PersistentDataType.STRING, encoded);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        String encoded = sessionDeaths.get(player.getUniqueId());
        if (encoded != null) player.getPersistentDataContainer().set(lastDeath, PersistentDataType.STRING, encoded);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sessionDeaths.remove(event.getPlayer().getUniqueId());
    }

    private String savedDeath(Player player) {
        String session = sessionDeaths.get(player.getUniqueId());
        return session != null ? session : player.getPersistentDataContainer().get(lastDeath, PersistentDataType.STRING);
    }

    private void findReturn(Location at, BooleanSupplier active, Consumer<Location> result) {
        if (at == null) {
            result.accept(null);
            return;
        }
        World world = at.getWorld();
        world.getChunkAtAsync(at, true).whenComplete((chunk, error) -> {
            if (!active.getAsBoolean()) return;
            result.accept(error != null || chunk == null ? null : nearby(at));
        });
    }

    private Location nearby(Location at) {
        if (canLand(at)) return at;
        World world = at.getWorld();
        int startY = Math.clamp(at.getBlockY(), world.getMinHeight() + 1, world.getMaxHeight() - 2);
        for (int radius = 0; radius <= 5; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    int x = at.getBlockX() + dx;
                    int z = at.getBlockZ() + dz;
                    if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                    for (int step = 0; step <= 12; step++) {
                        int dy = step % 2 == 0 ? step / 2 : -(step + 1) / 2;
                        Location candidate = new Location(world, x + 0.5, startY + dy, z + 0.5, at.getYaw(), at.getPitch());
                        if (canLand(candidate)) return candidate;
                    }
                }
            }
        }
        return null;
    }

    private boolean canLand(Location at) {
        World world = at.getWorld();
        return at.getY() >= world.getMinHeight() + 1 && at.getY() < world.getMaxHeight() - 1
                && world.getWorldBorder().isInside(at) && WarmupTeleports.safeBase(at);
    }

    public static void announce(JavaPlugin plugin, PlayerDeathEvent event, Player killer, PackText text, BedrockClients clients) {
        if (event.deathMessage() == null) return;
        String name = event.getEntity().getName();
        Component javaMessage = message(event, killer, text, text.render("&c:last:caveira: &f" + name));
        if (Bukkit.getOnlinePlayers().stream().noneMatch(clients::isBedrock)) {
            event.deathMessage(javaMessage);
            return;
        }

        Player victim = event.getEntity();
        Team team = victim.getScoreboard().getEntryTeam(name);
        Team.OptionStatus visibility = team == null ? Team.OptionStatus.ALWAYS : team.getOption(Team.Option.DEATH_MESSAGE_VISIBILITY);
        Component compactPrefix = clients.usesFixedIcons() ? text.bedrock(":last:caveira: &f" + name, true)
                : text.legacy("&c[X] &f" + name);
        Component compact = message(event, killer, text, compactPrefix);
        Map<UUID, Component> recipients = new LinkedHashMap<>();
        if (Boolean.TRUE.equals(victim.getWorld().getGameRuleValue(GameRules.SHOW_DEATH_MESSAGES))) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                boolean teammate = team != null && team.hasEntry(player.getName());
                boolean visible = switch (visibility) {
                    case ALWAYS -> true;
                    case NEVER -> false;
                    case FOR_OWN_TEAM -> teammate;
                    case FOR_OTHER_TEAMS -> !teammate;
                };
                if (visible) recipients.put(player.getUniqueId(), clients.isBedrock(player) ? compact : javaMessage);
            }
        }
        event.deathMessage(null);
        if (!recipients.isEmpty()) plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (event.isCancelled() || event.deathMessage() != null) return;
            recipients.forEach((id, line) -> {
                Player viewer = Bukkit.getPlayer(id);
                if (viewer != null) viewer.sendMessage(line);
            });
            Bukkit.getConsoleSender().sendMessage(javaMessage);
        });
    }

    private static Component message(PlayerDeathEvent event, Player killer, PackText text, Component start) {
        String type = event.getDamageSource().getDamageType().getKey().getKey();
        String cause = switch (type) {
            case "fall" -> " caiu de um lugar alto!";
            case "fly_into_wall" -> " bateu em uma parede durante o voo!";
            case "lava" -> " morreu na lava!";
            case "in_fire", "on_fire", "campfire", "hot_floor" -> " morreu queimado!";
            case "drown" -> " se afogou!";
            case "out_of_world" -> " caiu no vazio!";
            case "starve" -> " morreu de fome!";
            case "freeze" -> " morreu congelado!";
            case "explosion", "player_explosion", "bad_respawn_point" -> " morreu em uma explosão!";
            case "suffocation", "in_wall", "cramming" -> " morreu sufocado!";
            case "wither", "wither_skull" -> " sucumbiu ao efeito de Wither!";
            case "falling_anvil", "falling_block", "falling_stalactite" -> " foi esmagado!";
            case "arrow", "trident", "mob_projectile" -> " foi atingido por um projétil!";
            case "cactus", "sweet_berry_bush", "sting" -> " morreu perfurado!";
            case "lightning_bolt" -> " foi atingido por um raio!";
            case "magic", "indirect_magic", "dragon_breath" -> " sucumbiu à magia!";
            case "stalagmite" -> " caiu sobre uma estalagmite!";
            default -> " morreu no servidor!";
        };
        if (killer != null) {
            if (cause.equals(" morreu no servidor!")) {
                return start.append(text.legacy(" &ffoi eliminado por &c" + killer.getName() + "&f!"));
            }
            return start.append(text.legacy("&f" + cause.substring(0, cause.length() - 1)
                    + " &8· &7Eliminação de &c" + killer.getName() + "&f!"));
        }
        Entity source = event.getDamageSource().getCausingEntity();
        if (source != null && !source.equals(event.getEntity()) && cause.equals(" morreu no servidor!")) {
            return start.append(text.legacy(" &ffoi morto por ")).append(source.name()).append(text.legacy("&f!"));
        }
        return start.append(text.legacy("&f" + cause));
    }
}
