package me.tasfiq.eggholder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToLongFunction;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

/** Per-match and lifetime player statistics, persisted to {@code stats.yml}. */
public final class StatsService {

    public enum Category {
        KILLS("kills", "Kills"),
        EGG("egg", "Egg hold time"),
        CRYSTALS("crystals", "Crystals captured"),
        DEATHS("deaths", "Deaths");

        private final String id;
        private final String title;

        Category(String id, String title) {
            this.id = id;
            this.title = title;
        }

        public String id() {
            return id;
        }

        public String title() {
            return title;
        }

        public static Category fromId(String raw) {
            for (Category category : values()) {
                if (category.id.equalsIgnoreCase(raw)) {
                    return category;
                }
            }
            return null;
        }
    }

    /** Mutable counters for one player. */
    public static final class Entry {
        private String name;
        private int kills;
        private int deaths;
        private int crystals;
        private long eggSeconds;
        private int matches;

        Entry(String name) {
            this.name = name;
        }

        public String name() {
            return name;
        }

        public int kills() {
            return kills;
        }

        public int deaths() {
            return deaths;
        }

        public int crystals() {
            return crystals;
        }

        public long eggSeconds() {
            return eggSeconds;
        }

        public int matches() {
            return matches;
        }

        long value(Category category) {
            return switch (category) {
                case KILLS -> kills;
                case EGG -> eggSeconds;
                case CRYSTALS -> crystals;
                case DEATHS -> deaths;
            };
        }

        boolean isEmpty() {
            return kills == 0 && deaths == 0 && crystals == 0 && eggSeconds == 0L;
        }
    }

    private final EggHolderPlugin plugin;
    private final File file;
    private final Map<UUID, Entry> lifetime = new LinkedHashMap<>();
    private final Map<UUID, Entry> match = new LinkedHashMap<>();

    public StatsService(EggHolderPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "stats.yml");
    }

    public void load() {
        lifetime.clear();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection players = yaml.getConfigurationSection("players");
        if (players == null) {
            return;
        }
        for (String key : players.getKeys(false)) {
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException exception) {
                continue;
            }
            ConfigurationSection section = players.getConfigurationSection(key);
            if (section == null) {
                continue;
            }
            Entry entry = new Entry(section.getString("name", "Unknown"));
            entry.kills = Math.max(0, section.getInt("kills"));
            entry.deaths = Math.max(0, section.getInt("deaths"));
            entry.crystals = Math.max(0, section.getInt("crystals"));
            entry.eggSeconds = Math.max(0L, section.getLong("egg-seconds"));
            entry.matches = Math.max(0, section.getInt("matches"));
            lifetime.put(id, entry);
        }
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Entry> mapEntry : lifetime.entrySet()) {
            Entry entry = mapEntry.getValue();
            String path = "players." + mapEntry.getKey();
            yaml.set(path + ".name", entry.name);
            yaml.set(path + ".kills", entry.kills);
            yaml.set(path + ".deaths", entry.deaths);
            yaml.set(path + ".crystals", entry.crystals);
            yaml.set(path + ".egg-seconds", entry.eggSeconds);
            yaml.set(path + ".matches", entry.matches);
        }
        try {
            plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException exception) {
            plugin.getLogger().log(Level.WARNING, "Could not save stats.yml", exception);
        }
    }

    public void addKill(Player player) {
        bump(player, entry -> entry.kills++);
    }

    public void addDeath(Player player) {
        bump(player, entry -> entry.deaths++);
    }

    public void addCrystal(Player player) {
        bump(player, entry -> entry.crystals++);
    }

    public void addEggSecond(Player player) {
        bump(player, entry -> entry.eggSeconds++);
    }

    private void bump(Player player, java.util.function.Consumer<Entry> change) {
        if (player == null) {
            return;
        }
        change.accept(match.computeIfAbsent(player.getUniqueId(), id -> new Entry(player.getName())));
        change.accept(lifetime.computeIfAbsent(player.getUniqueId(), id -> new Entry(player.getName())));
        lifetime.get(player.getUniqueId()).name = player.getName();
    }

    public Entry lifetimeOf(UUID id) {
        return lifetime.get(id);
    }

    public Entry matchOf(UUID id) {
        return match.get(id);
    }

    public Entry lifetimeByName(String name) {
        for (Entry entry : lifetime.values()) {
            if (entry.name.equalsIgnoreCase(name)) {
                return entry;
            }
        }
        return null;
    }

    /** Highest values first; entries with a zero value are left out. */
    public List<Entry> top(Category category, boolean matchOnly, int limit) {
        ToLongFunction<Entry> value = entry -> entry.value(category);
        List<Entry> entries = new ArrayList<>((matchOnly ? match : lifetime).values());
        entries.removeIf(entry -> value.applyAsLong(entry) <= 0L);
        entries.sort(Comparator.comparingLong(value).reversed().thenComparing(entry -> entry.name.toLowerCase(java.util.Locale.ROOT)));
        return entries.size() > limit ? new ArrayList<>(entries.subList(0, limit)) : entries;
    }

    public static String formatValue(Category category, long value) {
        if (category != Category.EGG) {
            return Long.toString(value);
        }
        long minutes = value / 60L;
        long seconds = value % 60L;
        return minutes > 0 ? minutes + "m " + seconds + "s" : seconds + "s";
    }

    public void startMatch() {
        match.clear();
    }

    /** Called when a match ends: counts the match for participants, saves, and tells everyone how it went. */
    public void finishMatch() {
        for (UUID id : match.keySet()) {
            Entry entry = lifetime.get(id);
            if (entry != null) {
                entry.matches++;
            }
        }
        save();
        if (match.isEmpty()) {
            return;
        }

        MessageManager messages = plugin.getMessageManager();
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendMessage(TextUtil.component(messages.raw("stats-summary-header")));
            for (Category category : List.of(Category.KILLS, Category.EGG, Category.CRYSTALS)) {
                List<Entry> best = top(category, true, 1);
                String text = best.isEmpty()
                        ? messages.raw("stats-summary-none")
                        : TextUtil.replacePlaceholders(messages.raw("stats-summary-line"), Map.of(
                                "%title%", category.title(),
                                "%player%", best.get(0).name(),
                                "%value%", formatValue(category, best.get(0).value(category))));
                player.sendMessage(TextUtil.component(text));
            }
            Entry mine = match.get(player.getUniqueId());
            if (mine != null) {
                player.sendMessage(TextUtil.component(TextUtil.replacePlaceholders(messages.raw("stats-summary-personal"), Map.of(
                        "%kills%", Integer.toString(mine.kills),
                        "%deaths%", Integer.toString(mine.deaths),
                        "%egg%", formatValue(Category.EGG, mine.eggSeconds),
                        "%crystals%", Integer.toString(mine.crystals)))));
            }
        }
    }
}
