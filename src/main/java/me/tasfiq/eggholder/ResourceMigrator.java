package me.tasfiq.eggholder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Replaces an outdated user copy of a bundled YAML file with the new default, keeping a backup.
 * Files carry a {@code file-version}; a missing or lower value in the user's copy triggers the migration.
 */
final class ResourceMigrator {
    static final String VERSION_KEY = "file-version";

    private ResourceMigrator() {
    }

    /** Migrates using the file-version declared in the bundled copy of the resource. */
    static void migrate(JavaPlugin plugin, String fileName) {
        java.io.InputStream stream = plugin.getResource(fileName);
        if (stream == null) {
            return;
        }
        try (java.io.InputStreamReader reader = new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)) {
            int bundled = YamlConfiguration.loadConfiguration(reader).getInt(VERSION_KEY, 0);
            if (bundled > 0) {
                migrate(plugin, fileName, bundled);
            }
        } catch (IOException ignored) {
            // Nothing to migrate if the bundled resource cannot be read.
        }
    }

    static void migrate(JavaPlugin plugin, String fileName, int currentVersion) {
        File file = new File(plugin.getDataFolder(), fileName);
        if (!file.exists()) {
            return;
        }
        int existing = YamlConfiguration.loadConfiguration(file).getInt(VERSION_KEY, 0);
        if (existing >= currentVersion) {
            return;
        }
        File backup = new File(plugin.getDataFolder(), fileName + ".old-v" + existing);
        try {
            Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
            plugin.saveResource(fileName, true);
            plugin.getLogger().info(fileName + " was updated to the new format. Your previous file was kept as " + backup.getName() + ".");
        } catch (IOException | IllegalArgumentException exception) {
            plugin.getLogger().log(Level.WARNING, "Could not update " + fileName + "; keeping the existing file", exception);
        }
    }
}
