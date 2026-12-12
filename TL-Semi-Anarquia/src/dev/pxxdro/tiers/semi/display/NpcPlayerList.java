package dev.pxxdro.tiers.semi.display;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

public final class NpcPlayerList {
    private final PlayerListPackets packets;
    private final Constructor<?> profile;
    private final Constructor<?> properties;
    private final Constructor<?> remove;
    private final Object survival;
    private final EnumSet<?> addActions;
    private final Function<String, Component> format;
    private final Set<UUID> viewers = new HashSet<>();
    private List<String> current = List.of();
    private Object currentPacket;

    public NpcPlayerList(ClassLoader loader, Function<String, Component> format) throws ReflectiveOperationException {
        this.format = format;
        packets = new PlayerListPackets(loader);
        Class<?> removePacket = loader.loadClass("net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket");
        Class<?> profileType = loader.loadClass("com.mojang.authlib.GameProfile");
        Class<?> propertyMap = loader.loadClass("com.mojang.authlib.properties.PropertyMap");
        profile = profileType.getConstructor(UUID.class, String.class, propertyMap);
        properties = loader.loadClass("io.papermc.paper.profile.MutablePropertyMap").getConstructor();
        remove = removePacket.getConstructor(List.class);
        survival = packets.survival();
        addActions = packets.actions(List.of("ADD_PLAYER", "UPDATE_GAME_MODE", "UPDATE_LISTED", "UPDATE_LATENCY",
                "UPDATE_DISPLAY_NAME", "UPDATE_HAT", "UPDATE_LIST_ORDER"));
    }

    public void update(Collection<? extends Player> players, List<String> names) throws ReflectiveOperationException {
        if (!current.equals(names)) {
            Object nextPacket = names.isEmpty() ? null : addPacket(names);
            Object oldRemoval = current.isEmpty() ? null : remove.newInstance(current.stream().map(NpcPlayerList::id).toList());
            for (Player player : players) {
                if (oldRemoval != null && viewers.contains(player.getUniqueId())) packets.send(player, oldRemoval);
            }
            viewers.clear();
            current = List.copyOf(names);
            currentPacket = nextPacket;
        }
        if (currentPacket == null) return;
        Set<UUID> online = new HashSet<>();
        for (Player player : players) {
            UUID uuid = player.getUniqueId();
            online.add(uuid);
            if (!viewers.contains(uuid) && packets.send(player, currentPacket)) viewers.add(uuid);
        }
        viewers.retainAll(online);
    }

    public void forget(Player player) {
        viewers.remove(player.getUniqueId());
    }

    private Object addPacket(List<String> names) throws ReflectiveOperationException {
        List<Object> entries = new ArrayList<>(names.size());
        for (String name : names) {
            UUID uuid = id(name);
            Object gameProfile = profile.newInstance(uuid, name, properties.newInstance());
            entries.add(packets.entry(uuid, gameProfile, 45 + Math.floorMod(name.hashCode(), 80), survival, format.apply(name)));
        }
        return packets.update(addActions, entries);
    }

    private static UUID id(String name) {
        return UUID.nameUUIDFromBytes(("tlsemi:npc:" + name.toLowerCase(Locale.ROOT)).getBytes(StandardCharsets.UTF_8));
    }

}
