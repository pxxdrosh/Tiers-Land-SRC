package dev.pxxdro.tiers.semi.survival;

import dev.pxxdro.tiers.semi.guild.Guilds;
import dev.pxxdro.tiers.semi.rp.PackText;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

public final class Perks {
    private Perks() {}

    public static boolean staff(CommandSender sender) {
        return sender.hasPermission("tlsemi.perks.staff") || sender.hasPermission("tllobby.rank.owner")
                || sender.hasPermission("tllobby.rank.admin") || sender.hasPermission("tllobby.rank.mod")
                || sender.hasPermission("tllobby.rank.trial");
    }

    public static boolean vip(CommandSender sender) {
        return staff(sender) || sender.hasPermission("tlsemi.perks.vip") || sender.hasPermission("tllobby.rank.vip");
    }

    public static void register(JavaPlugin plugin, PackText text, Guilds guilds) {
        plugin.registerCommand("staffchat", "Conversa privada da equipe.", List.of("sc"), new BasicCommand() {
            @Override
            public void execute(CommandSourceStack source, String[] args) {
                CommandSender sender = source.getSender();
                if (!staff(sender)) return;
                String body = String.join(" ", args).strip();
                if (body.isEmpty()) {
                    sender.sendMessage(text.legacy("&cUse /staffchat <mensagem>."));
                    return;
                }
                String tag = sender instanceof Player player ? guilds.suffix(player.getUniqueId()) : "";
                Component line = text.legacy("&8[&dStaff&8] &f" + sender.getName() + tag + "&7: ").append(Component.text(body));
                Bukkit.getOnlinePlayers().stream().filter(Perks::staff).forEach(player -> player.sendMessage(line));
                Bukkit.getConsoleSender().sendMessage(line);
            }

            @Override
            public boolean canUse(CommandSender sender) {
                return staff(sender);
            }
        });
    }
}
