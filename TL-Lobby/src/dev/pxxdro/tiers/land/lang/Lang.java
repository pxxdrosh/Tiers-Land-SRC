package dev.pxxdro.tiers.land.lang;

import dev.pxxdro.tiers.land.data.LobbyPlayerManager;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class Lang {

    private final LobbyPlayerManager playerManager;

    public Lang(LobbyPlayerManager playerManager) {
        this.playerManager = playerManager;
    }

    public boolean isEnglish(CommandSender sender) {
        return sender instanceof Player p && playerManager.get(p).isEnglish();
    }

    public String tr(CommandSender sender, String pt, String en) {
        return isEnglish(sender) ? en : pt;
    }
}
