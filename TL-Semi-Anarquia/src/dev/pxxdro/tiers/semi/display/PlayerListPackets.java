package dev.pxxdro.tiers.semi.display;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class PlayerListPackets {
    private final Method getHandle;
    private final Field connection;
    private final Method send;
    private final Constructor<?> entry;
    private final Constructor<?> update;
    private final Method asVanilla;
    private final Class<?> actionType;
    private final Class<?> gameType;
    private final EnumSet<?> nameAction;

    PlayerListPackets(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> craftPlayer = loader.loadClass("org.bukkit.craftbukkit.entity.CraftPlayer");
        Class<?> serverPlayer = loader.loadClass("net.minecraft.server.level.ServerPlayer");
        Class<?> packet = loader.loadClass("net.minecraft.network.protocol.Packet");
        Class<?> updatePacket = loader.loadClass("net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket");
        Class<?> profileType = loader.loadClass("com.mojang.authlib.GameProfile");
        Class<?> vanillaComponent = loader.loadClass("net.minecraft.network.chat.Component");
        Class<?> chatSession = loader.loadClass("net.minecraft.network.chat.RemoteChatSession$Data");
        Class<?> adventure = loader.loadClass("io.papermc.paper.adventure.PaperAdventure");

        gameType = loader.loadClass("net.minecraft.world.level.GameType");
        actionType = loader.loadClass(updatePacket.getName() + "$Action");
        getHandle = craftPlayer.getMethod("getHandle");
        connection = serverPlayer.getField("connection");
        send = connection.getType().getMethod("send", packet);
        entry = loader.loadClass(updatePacket.getName() + "$Entry").getConstructor(UUID.class, profileType,
                boolean.class, int.class, gameType, vanillaComponent, boolean.class, int.class, chatSession);
        update = updatePacket.getConstructor(EnumSet.class, List.class);
        asVanilla = adventure.getMethod("asVanilla", Component.class);
        nameAction = actions(List.of("UPDATE_DISPLAY_NAME"));
    }

    Object displayNames(Map<UUID, Component> names) throws ReflectiveOperationException {
        List<Object> entries = new ArrayList<>(names.size());
        Object mode = survival();
        for (var name : names.entrySet()) {
            entries.add(entry(name.getKey(), null, 0, mode, name.getValue()));
        }
        return update(nameAction, entries);
    }

    Object entry(UUID id, Object profile, int ping, Object mode, Component displayName) throws ReflectiveOperationException {
        return entry.newInstance(id, profile, true, ping, mode, asVanilla.invoke(null, displayName), true, 0, null);
    }

    Object update(EnumSet<?> actions, List<Object> entries) throws ReflectiveOperationException {
        return update.newInstance(actions, entries);
    }

    Object survival() throws ReflectiveOperationException {
        return gameType.getField("SURVIVAL").get(null);
    }

    boolean send(Player viewer, Object packet) throws ReflectiveOperationException {
        Object listener = connection.get(getHandle.invoke(viewer));
        if (listener == null) return false;
        send.invoke(listener, packet);
        return true;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    EnumSet<?> actions(Collection<String> names) throws ReflectiveOperationException {
        EnumSet result = EnumSet.noneOf(actionType.asSubclass(Enum.class));
        for (String name : names) result.add((Enum) actionType.getField(name).get(null));
        return result;
    }
}
