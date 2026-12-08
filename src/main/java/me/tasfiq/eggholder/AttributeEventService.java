package me.tasfiq.eggholder;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitTask;

/**
 * Temporary attribute-based chaos events (low gravity, tiny players).
 * Original base values are remembered in memory and in {@code attribute-restore.yml}, so a crash or a player who
 * is offline when an event ends is still restored the next time they join.
 */
public final class AttributeEventService implements Listener {

    public enum ChaosEvent {
        LOW_GRAVITY("low-gravity", 0.35D, List.of("gravity", "generic.gravity")),
        TINY("tiny", 0.6D, List.of("scale", "generic.scale"));

        private final String id;
        private final double multiplier;
        private final List<String> keys;

        ChaosEvent(String id, double multiplier, List<String> keys) {
            this.id = id;
            this.multiplier = multiplier;
            this.keys = keys;
        }

        public String id() {
            return id;
        }

        public double multiplier() {
            return multiplier;
        }
    }

    private final EggHolderPlugin plugin;
    private final File file;
    /** Dots in attribute keys are stored as underscores. Player -> attribute key -> original base value, for every player whose attribute is currently modified. */
    private final Map<UUID, Map<String, Double>> originals = new HashMap<>();
    private ChaosEvent active;
    private BukkitTask endTask;

    public AttributeEventService(EggHolderPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "attribute-restore.yml");
    }

    public void load() {
        originals.clear();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (String uuidText : yaml.getKeys(false)) {
            ConfigurationSection section = yaml.getConfigurationSection(uuidText);
            if (section == null) {
                continue;
            }
            try {
                Map<String, Double> values = new HashMap<>();
                for (String key : section.getKeys(false)) {
                    values.put(key, section.getDouble(key));
                }
                originals.put(UUID.fromString(uuidText), values);
            } catch (IllegalArgumentException ignored) {
                // Skip corrupt entries.
            }
        }
    }

    public boolean isActive() {
        return active != null;
    }

    public ChaosEvent getActive() {
        return active;
    }

    /** Applies the event to the given players for the given number of seconds. Returns false if nothing was applied. */
    public boolean start(ChaosEvent event, Collection<? extends Player> players, int seconds) {
        if (active != null) {
            return false;
        }
        int applied = 0;
        for (Player player : players) {
            if (apply(player, event)) {
                applied++;
            }
        }
        if (applied == 0) {
            return false;
        }
        active = event;
        save();
        endTask = Bukkit.getScheduler().runTaskLater(plugin, this::stop, Math.max(1, seconds) * 20L);
        return true;
    }

    /** Ends the running event and restores every online player; offline players are restored when they rejoin. */
    public void stop() {
        if (endTask != null) {
            endTask.cancel();
            endTask = null;
        }
        boolean wasActive = active != null;
        active = null;
        for (Player player : Bukkit.getOnlinePlayers()) {
            restore(player);
        }
        save();
        if (wasActive) {
            plugin.getMessageManager().broadcastPrefixed("chaos-ended", Map.of());
        }
    }

    private boolean apply(Player player, ChaosEvent event) {
        boolean changed = false;
        for (String key : event.keys) {
            Attribute attribute = resolve(key);
            AttributeInstance instance = attribute == null ? null : player.getAttribute(attribute);
            if (instance == null) {
                continue;
            }
            Map<String, Double> saved = originals.computeIfAbsent(player.getUniqueId(), id -> new HashMap<>());
            // Never overwrite a remembered original, or a second event would make the modified value permanent.
            saved.putIfAbsent(key, instance.getBaseValue());
            instance.setBaseValue(saved.get(key) * event.multiplier);
            changed = true;
            break;
        }
        return changed;
    }

    private void restore(Player player) {
        Map<String, Double> saved = originals.remove(player.getUniqueId());
        if (saved == null) {
            return;
        }
        for (Map.Entry<String, Double> entry : saved.entrySet()) {
            Attribute attribute = resolve(entry.getKey());
            AttributeInstance instance = attribute == null ? null : player.getAttribute(attribute);
            if (instance != null) {
                instance.setBaseValue(entry.getValue());
            }
        }
    }

    /** Sets one attribute's base value until {@link #release} or {@link #stop}; returns false if this server lacks it. */
    public boolean hold(Player player, String key, double value) {
        Attribute attribute = resolve(key);
        AttributeInstance instance = attribute == null ? null : player.getAttribute(attribute);
        if (instance == null) {
            return false;
        }
        Map<String, Double> saved = originals.computeIfAbsent(player.getUniqueId(), id -> new HashMap<>());
        if (!saved.containsKey(key)) {
            saved.put(key, instance.getBaseValue());
            save();
        }
        if (instance.getBaseValue() != value) {
            instance.setBaseValue(value);
        }
        return true;
    }

    /** Puts one held attribute back to its remembered original. */
    public void release(Player player, String key) {
        Map<String, Double> saved = originals.get(player.getUniqueId());
        if (saved == null || !saved.containsKey(key)) {
            return;
        }
        Attribute attribute = resolve(key);
        AttributeInstance instance = attribute == null ? null : player.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(saved.get(key));
        }
        saved.remove(key);
        if (saved.isEmpty()) {
            originals.remove(player.getUniqueId());
        }
        save();
    }

    static Attribute resolve(String key) {
        Attribute attribute = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(key));
        if (attribute == null && key.indexOf('_') > 0) {
            // Older attribute-restore.yml files stored "generic.gravity" as "generic_gravity".
            attribute = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(key.replaceFirst("_", ".")));
        }
        return attribute;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (active == null && originals.containsKey(event.getPlayer().getUniqueId())) {
            restore(event.getPlayer());
            save();
        }
    }

    public void shutdown() {
        if (endTask != null) {
            endTask.cancel();
            endTask = null;
        }
        active = null;
        for (Player player : Bukkit.getOnlinePlayers()) {
            restore(player);
        }
        save();
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, Map<String, Double>> entry : originals.entrySet()) {
            for (Map.Entry<String, Double> value : entry.getValue().entrySet()) {
                yaml.set(entry.getKey() + "." + value.getKey().replace('.', '_'), value.getValue());
            }
        }
        try {
            plugin.getDataFolder().mkdirs();
            yaml.save(file);
        } catch (IOException exception) {
            plugin.getLogger().log(Level.WARNING, "Could not save attribute-restore.yml", exception);
        }
    }
}
