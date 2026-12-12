package dev.pxxdro.tiers.semi.guild;

import dev.pxxdro.tiers.semi.storage.AtomicYaml;
import dev.pxxdro.tiers.semi.teleport.BaseLocation;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class Guilds {
    private final Path file;
    private final Logger logger;
    private final int capacity;
    private final int inviteSeconds;
    private final int betrayalSeconds;
    private final Map<String, Guild> guilds = new HashMap<>();
    private final Map<UUID, String> membership = new HashMap<>();
    private final Map<UUID, Map<String, Long>> invites = new HashMap<>();
    private final Map<String, Long> requests = new HashMap<>();
    private final Map<String, Long> brokenAlliances = new HashMap<>();
    private boolean dirty;

    public Guilds(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        this(plugin.getDataFolder().toPath().resolve("guildas.yml"), plugin.getConfig(), plugin.getLogger());
    }

    Guilds(Path file, ConfigurationSection config, Logger logger) throws IOException, InvalidConfigurationException {
        this.file = file;
        this.logger = logger;
        capacity = Math.clamp(config.getInt("guilds.max-members", 12), 2, 100);
        inviteSeconds = Math.clamp(config.getInt("guilds.invite-seconds", 120), 10, 3600);
        betrayalSeconds = Math.clamp(config.getInt("guilds.betrayal-seconds", 600), 0, 86_400);
        load();
    }

    public Guild get(UUID player) {
        return guilds.get(membership.get(player));
    }

    public String suffix(UUID player) {
        Guild guild = get(player);
        return guild == null ? "" : " &7[" + guild.tag + "]";
    }

    public Guild find(String tag) {
        return guilds.get(tag.toUpperCase(Locale.ROOT));
    }

    public boolean friendly(UUID first, UUID second) {
        Guild from = get(first);
        Guild to = get(second);
        return from != null && to != null && (from == to || from.allies.contains(to.tag));
    }

    public boolean betrayal(UUID first, UUID second, long now) {
        Guild from = get(first);
        Guild to = get(second);
        return from != null && to != null && from != to && !from.allies.contains(to.tag)
                && brokenAlliances.getOrDefault(pair(from.tag, to.tag), 0L) > now;
    }

    public String create(UUID owner, String tag, String name) {
        String key = tag.toUpperCase(Locale.ROOT);
        if (get(owner) != null) return "Saia da guilda atual antes de criar outra.";
        if (!key.matches("[A-Z0-9]{2,5}")) return "A TAG deve ter de 2 a 5 letras ou números.";
        if (!name.matches("[\\p{L}\\p{N} _-]{3,24}")) return "O nome precisa ter de 3 a 24 caracteres válidos.";
        if (guilds.containsKey(key)) return "Já existe uma guilda com essa TAG.";
        Guild guild = new Guild(key, name, owner);
        guild.members.add(owner);
        guilds.put(key, guild);
        membership.put(owner, key);
        saveChange();
        return null;
    }

    public String invite(UUID owner, UUID target, long now) {
        Guild guild = owned(owner);
        if (guild == null) return "Apenas o líder pode convidar jogadores.";
        if (get(target) != null) return "Esse jogador já tem uma guilda.";
        if (guild.members.size() >= capacity) return "A guilda está cheia.";
        invites.computeIfAbsent(target, id -> new HashMap<>()).put(guild.tag, now + inviteSeconds);
        return null;
    }

    public String accept(UUID player, String tag, long now) {
        if (get(player) != null) return "Você já está em uma guilda.";
        Guild guild = find(tag);
        Map<String, Long> playerInvites = invites.getOrDefault(player, Map.of());
        if (guild == null || playerInvites.getOrDefault(guild.tag, 0L) <= now) return "Você não recebeu um convite ativo dessa guilda.";
        if (guild.members.size() >= capacity) return "A guilda está cheia.";
        guild.members.add(player);
        membership.put(player, guild.tag);
        invites.remove(player);
        saveChange();
        return null;
    }

    public String leave(UUID player) {
        Guild guild = get(player);
        if (guild == null) return "Você não está em uma guilda.";
        if (guild.owner.equals(player)) return "Transfira a liderança ou dissolva a guilda antes de sair.";
        removeMember(guild, player);
        return null;
    }

    public String kick(UUID owner, UUID target) {
        Guild guild = owned(owner);
        if (guild == null) return "Apenas o líder pode expulsar membros.";
        if (owner.equals(target) || !guild.members.contains(target)) return "Escolha outro membro da guilda.";
        removeMember(guild, target);
        return null;
    }

    public String transfer(UUID owner, UUID target) {
        Guild guild = owned(owner);
        if (guild == null) return "Apenas o líder pode transferir a liderança.";
        if (owner.equals(target) || !guild.members.contains(target)) return "Escolha outro membro da guilda.";
        guild.owner = target;
        saveChange();
        return null;
    }

    public String disband(UUID owner) {
        Guild guild = owned(owner);
        if (guild == null) return "Apenas o líder pode dissolver a guilda.";
        guild.members.forEach(membership::remove);
        guilds.remove(guild.tag);
        guilds.values().forEach(other -> other.allies.remove(guild.tag));
        invites.values().forEach(available -> available.remove(guild.tag));
        requests.keySet().removeIf(key -> includes(key, guild.tag));
        brokenAlliances.keySet().removeIf(key -> includes(key, guild.tag));
        saveChange();
        return null;
    }

    public String setBase(UUID owner, BaseLocation base) {
        Guild guild = owned(owner);
        if (guild == null) return "Apenas o líder pode alterar a base da guilda.";
        guild.base = base;
        saveChange();
        return null;
    }

    public String alliance(UUID owner, String target, long now) {
        Guild from = owned(owner);
        Guild to = find(target);
        if (from == null) return "Apenas o líder pode propor alianças.";
        if (to == null || from == to) return "Escolha outra guilda existente.";
        if (from.allies.contains(to.tag)) return "As guildas já são aliadas.";
        requests.put(pair(from.tag, to.tag), now + inviteSeconds);
        return null;
    }

    public String acceptAlliance(UUID owner, String target, long now) {
        Guild from = owned(owner);
        Guild to = find(target);
        if (from == null) return "Apenas o líder pode aceitar alianças.";
        if (to == null || requests.getOrDefault(pair(to.tag, from.tag), 0L) <= now) return "Essa proposta de aliança não está ativa.";
        from.allies.add(to.tag);
        to.allies.add(from.tag);
        requests.remove(pair(to.tag, from.tag));
        requests.remove(pair(from.tag, to.tag));
        brokenAlliances.remove(pair(from.tag, to.tag));
        brokenAlliances.remove(pair(to.tag, from.tag));
        saveChange();
        return null;
    }

    public String endAlliance(UUID owner, String target, long now) {
        Guild from = owned(owner);
        Guild to = find(target);
        if (from == null) return "Apenas o líder pode desfazer alianças.";
        if (to == null || !from.allies.remove(to.tag)) return "As guildas não são aliadas.";
        to.allies.remove(from.tag);
        if (betrayalSeconds > 0) brokenAlliances.put(pair(from.tag, to.tag), now + betrayalSeconds);
        saveChange();
        return null;
    }

    public void prune(long now) {
        invites.values().forEach(available -> available.values().removeIf(expiry -> expiry <= now));
        invites.values().removeIf(Map::isEmpty);
        requests.values().removeIf(expiry -> expiry <= now);
        dirty |= brokenAlliances.values().removeIf(expiry -> expiry <= now);
    }

    public void save() {
        if (!dirty) return;
        YamlConfiguration data = new YamlConfiguration();
        for (Guild guild : guilds.values()) {
            String node = "guilds." + guild.tag + ".";
            data.set(node + "name", guild.name);
            data.set(node + "owner", guild.owner.toString());
            data.set(node + "members", guild.members.stream().map(UUID::toString).toList());
            data.set(node + "allies", guild.allies.stream().sorted().toList());
            if (guild.base != null) data.set(node + "base", guild.base.encode());
        }
        brokenAlliances.forEach((key, expiry) -> data.set("broken-alliances." + key, expiry));
        try {
            AtomicYaml.save(file, data);
            dirty = false;
        } catch (IOException error) {
            logger.log(Level.SEVERE, "Não foi possível salvar as guildas.", error);
        }
    }

    private void load() throws IOException, InvalidConfigurationException {
        YamlConfiguration data = AtomicYaml.load(file);
        ConfigurationSection section = data.getConfigurationSection("guilds");
        if (section != null) {
            for (String tag : section.getKeys(false)) {
                ConfigurationSection row = section.getConfigurationSection(tag);
                if (row == null || !tag.matches("[A-Z0-9]{2,5}")) throw new IllegalArgumentException("Guilda inválida: " + tag);
                Guild guild = new Guild(tag, row.getString("name", tag), UUID.fromString(row.getString("owner", "")));
                for (String member : row.getStringList("members")) {
                    UUID id = UUID.fromString(member);
                    if (membership.putIfAbsent(id, tag) != null) throw new IllegalArgumentException("Membro repetido em guildas: " + id);
                    guild.members.add(id);
                }
                if (!guild.members.contains(guild.owner)) throw new IllegalArgumentException("Líder ausente na guilda " + tag);
                guild.base = BaseLocation.decode(row.getString("base"));
                guild.allies.addAll(row.getStringList("allies"));
                guilds.put(tag, guild);
            }
        }
        for (Guild guild : guilds.values()) {
            for (String tag : guild.allies) {
                Guild ally = guilds.get(tag);
                if (ally == null || ally == guild || !ally.allies.contains(guild.tag)) {
                    throw new IllegalArgumentException("Aliança inconsistente: " + guild.tag + " e " + tag);
                }
            }
        }
        ConfigurationSection broken = data.getConfigurationSection("broken-alliances");
        if (broken != null) broken.getKeys(false).forEach(key -> brokenAlliances.put(key, broken.getLong(key)));
    }

    private Guild owned(UUID owner) {
        Guild guild = get(owner);
        return guild != null && guild.owner.equals(owner) ? guild : null;
    }

    private void removeMember(Guild guild, UUID player) {
        guild.members.remove(player);
        membership.remove(player);
        saveChange();
    }

    private void saveChange() {
        dirty = true;
        save();
    }

    private static String pair(String first, String second) {
        return first + "_" + second;
    }

    private static boolean includes(String pair, String tag) {
        return pair.startsWith(tag + "_") || pair.endsWith("_" + tag);
    }

    public static final class Guild {
        private final String tag;
        private final String name;
        private final Set<UUID> members = new LinkedHashSet<>();
        private final Set<String> allies = new HashSet<>();
        private UUID owner;
        private BaseLocation base;

        private Guild(String tag, String name, UUID owner) {
            this.tag = tag;
            this.name = name;
            this.owner = owner;
        }

        public String tag() { return tag; }
        public String name() { return name; }
        public UUID owner() { return owner; }
        public Set<UUID> members() { return Set.copyOf(members); }
        public Set<String> allies() { return Set.copyOf(allies); }
        public BaseLocation base() { return base; }
    }
}
