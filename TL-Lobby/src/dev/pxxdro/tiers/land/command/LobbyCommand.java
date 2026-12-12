package dev.pxxdro.tiers.land.command;

import dev.pxxdro.tiers.land.TLLobby;
import dev.pxxdro.tiers.land.config.LobbyConfig;
import dev.pxxdro.tiers.land.data.LobbyPlayerManager;
import dev.pxxdro.tiers.land.rp.RPEngineHook;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

public final class LobbyCommand implements CommandExecutor, TabCompleter {

    private final TLLobby plugin;
    private final LobbyConfig config;
    private final RPEngineHook rpHook;
    private final LobbyPlayerManager playerManager;

    public LobbyCommand(TLLobby plugin, LobbyConfig config, RPEngineHook rpHook, LobbyPlayerManager playerManager) {
        this.plugin = plugin;
        this.config = config;
        this.rpHook = rpHook;
        this.playerManager = playerManager;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        String cmdName = command.getName().toLowerCase();
        if ("setspawn".equals(cmdName)) {
            return handleSetSpawn(sender);
        }
        if ("spawn".equals(cmdName)) {
            return handleSpawn(sender);
        }
        if ("gamemode".equals(cmdName)) {
            return handleGamemode(sender, args);
        }

        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "reload" -> {
                if (!sender.hasPermission("tllobby.admin")) {
                    sendMsg(sender, config.getMsgNoPermission());
                    return true;
                }
                plugin.reloadPlugin();
                sendMsg(sender, config.getMsgReloaded());
            }
            case "setspawn" -> handleSetSpawn(sender);
            case "spawn" -> handleSpawn(sender);
            case "coins" -> handleNumericStat(sender, args, true);
            case "level" -> handleNumericStat(sender, args, false);
            default -> sendHelp(sender);
        }
        return true;
    }

    private boolean handleSetSpawn(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sendMsg(sender, config.getMsgOnlyPlayers());
            return true;
        }
        if (!sender.hasPermission("tllobby.admin")) {
            sendMsg(sender, config.getMsgNoPermission());
            return true;
        }
        config.setSpawnLocation(player.getLocation());
        sendMsg(sender, config.getMsgSpawnSet());
        return true;
    }

    private boolean handleSpawn(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sendMsg(sender, config.getMsgOnlyPlayers());
            return true;
        }
        if (config.getSpawnLocation() != null) {
            player.teleport(config.getSpawnLocation());
        }
        return true;
    }

    private boolean handleGamemode(CommandSender sender, String[] args) {
        boolean en = sender instanceof Player p && playerManager.get(p).isEnglish();
        if (!sender.hasPermission("tllobby.gamemode")) {
            sendMsg(sender, en ? "&cYou don't have permission for that." : config.getMsgNoPermission());
            return true;
        }
        if (args.length < 1) {
            sendMsg(sender, en ? "&cUsage: /gamemode <0|1|2|3|survival|creative|adventure|spectator> [player]" : config.getMsgGamemodeUsage());
            return true;
        }
        GameMode mode = parseGameMode(args[0]);
        if (mode == null) {
            sendMsg(sender, en ? "&cUsage: /gamemode <0|1|2|3|survival|creative|adventure|spectator> [player]" : config.getMsgGamemodeUsage());
            return true;
        }

        Player target;
        if (args.length >= 2) {
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sendMsg(sender, en ? "&cPlayer not found." : "&cJogador não encontrado.");
                return true;
            }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sendMsg(sender, config.getMsgOnlyPlayers());
            return true;
        }

        target.setGameMode(mode);
        boolean targetEn = playerManager.get(target).isEnglish();
        String targetModeLabel = formatGameModeName(mode, targetEn);
        sendMsg(target, (targetEn ? "&aGamemode changed to &f%gamemode%&a." : config.getMsgGamemodeChanged())
                .replace("%gamemode%", targetModeLabel));
        if (!target.equals(sender)) {
            String senderModeLabel = formatGameModeName(mode, en);
            sendMsg(sender, (en ? "&aGamemode of &f%player% &achanged to &f%gamemode%&a." : config.getMsgGamemodeChangedOther())
                    .replace("%player%", target.getName())
                    .replace("%gamemode%", senderModeLabel));
        }
        return true;
    }

    private GameMode parseGameMode(String input) {
        return switch (input.toLowerCase()) {
            case "0", "s", "survival", "sobrevivencia" -> GameMode.SURVIVAL;
            case "1", "c", "creative", "criativo" -> GameMode.CREATIVE;
            case "2", "a", "adventure", "aventura" -> GameMode.ADVENTURE;
            case "3", "sp", "spectator", "espectador" -> GameMode.SPECTATOR;
            default -> null;
        };
    }

    private String formatGameModeName(GameMode mode, boolean en) {
        return switch (mode) {
            case SURVIVAL -> en ? "Survival" : "Sobrevivência";
            case CREATIVE -> en ? "Creative" : "Criativo";
            case ADVENTURE -> en ? "Adventure" : "Aventura";
            case SPECTATOR -> en ? "Spectator" : "Espectador";
        };
    }

    private void handleNumericStat(CommandSender sender, String[] args, boolean isCoins) {
        if (!sender.hasPermission("tllobby.admin")) {
            sendMsg(sender, config.getMsgNoPermission());
            return;
        }
        if (args.length < 4) {
            sendMsg(sender, "&cUso: /TLLobby " + (isCoins ? "coins" : "level") + " <set|add> <jogador> <valor>");
            return;
        }
        String op = args[1].toLowerCase();
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            sendMsg(sender, "&cJogador não encontrado.");
            return;
        }
        long value;
        try {
            value = Long.parseLong(args[3]);
        } catch (NumberFormatException e) {
            sendMsg(sender, "&cValor inválido.");
            return;
        }

        LobbyPlayerManager.PlayerData data = playerManager.get(target);
        if (isCoins) {
            long updated = "add".equals(op) ? data.getCoins() + value : value;
            data.setCoins(updated);
            sendMsg(sender, "&aCoins de &f" + target.getName() + " &aatualizados para &e" + data.getCoins());
        } else {
            int updated = "add".equals(op) ? data.getLevel() + (int) value : (int) value;
            data.setLevel(updated);
            sendMsg(sender, "&aNível de &f" + target.getName() + " &aatualizado para &e" + data.getLevel());
        }
        plugin.refreshPlayer(target);
    }

    private void sendHelp(CommandSender sender) {
        sendMsg(sender, "&fComandos disponíveis:");
        sendMsg(sender, "&d/spawn &8- &7Teleporta ao spawn");
        if (sender.hasPermission("tllobby.gamemode")) {
            sendMsg(sender, "&d/gamemode <0|1|2|3> [jogador] &8- &7Altera modo de jogo");
        }
        if (sender.hasPermission("tllobby.admin")) {
            sendMsg(sender, "&d/setspawn &8- &7Define o spawn");
            sendMsg(sender, "&d/TLLobby reload &8- &7Recarrega config.yml");
            sendMsg(sender, "&d/TLLobby coins <set|add> <jogador> <valor>");
            sendMsg(sender, "&d/TLLobby level <set|add> <jogador> <valor>");
        }
    }

    private void sendMsg(CommandSender sender, String raw) {
        sender.sendMessage(rpHook.toComponent(raw));
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        String cmdName = command.getName().toLowerCase();
        if ("setspawn".equals(cmdName) || "spawn".equals(cmdName)) {
            return List.of();
        }
        if ("gamemode".equals(cmdName)) {
            if (!sender.hasPermission("tllobby.gamemode")) {
                return List.of();
            }
            List<String> list = new ArrayList<>();
            if (args.length == 1) {
                list.addAll(List.of("0", "1", "2", "3", "survival", "creative", "adventure", "spectator"));
            } else if (args.length == 2) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    list.add(p.getName());
                }
            }
            return list.stream()
                    .filter(s -> s.toLowerCase().startsWith(args[args.length - 1].toLowerCase()))
                    .toList();
        }

        List<String> suggestions = new ArrayList<>();
        if (args.length == 1) {
            suggestions.add("spawn");
            if (sender.hasPermission("tllobby.admin")) {
                suggestions.add("reload");
                suggestions.add("setspawn");
                suggestions.add("coins");
                suggestions.add("level");
            }
        } else if (args.length == 2 && ("coins".equalsIgnoreCase(args[0]) || "level".equalsIgnoreCase(args[0]))) {
            if (sender.hasPermission("tllobby.admin")) {
                suggestions.add("set");
                suggestions.add("add");
            }
        } else if (args.length == 3 && ("coins".equalsIgnoreCase(args[0]) || "level".equalsIgnoreCase(args[0]))) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                suggestions.add(p.getName());
            }
        }
        return suggestions.stream()
                .filter(s -> s.toLowerCase().startsWith(args[args.length - 1].toLowerCase()))
                .toList();
    }
}
