package me.tasfiq.eggholder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResourceMigratorTest {

    private JavaPlugin plugin(Path dir, String bundled) {
        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.getDataFolder()).thenReturn(dir.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(plugin.getResource(anyString())).thenAnswer(call -> new ByteArrayInputStream(bundled.getBytes(StandardCharsets.UTF_8)));
        doAnswer(call -> {
            Files.writeString(new File(dir.toFile(), call.getArgument(0, String.class)).toPath(), bundled);
            return null;
        }).when(plugin).saveResource(anyString(), anyBoolean());
        return plugin;
    }

    @Test
    void outdatedFileIsBackedUpAndReplaced(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("messages.yml"), "prefix: old\n");
        ResourceMigrator.migrate(plugin(dir, "file-version: 2\nprefix: new\n"), "messages.yml");

        assertEquals("new", YamlConfiguration.loadConfiguration(dir.resolve("messages.yml").toFile()).getString("prefix"));
        assertEquals("old", YamlConfiguration.loadConfiguration(dir.resolve("messages.yml.old-v0").toFile()).getString("prefix"));
    }

    @Test
    void currentFileIsLeftAlone(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("messages.yml"), "file-version: 2\nprefix: custom\n");
        ResourceMigrator.migrate(plugin(dir, "file-version: 2\nprefix: new\n"), "messages.yml");

        assertEquals("custom", YamlConfiguration.loadConfiguration(dir.resolve("messages.yml").toFile()).getString("prefix"));
        assertFalse(Files.exists(dir.resolve("messages.yml.old-v0")));
    }

    @Test
    void unversionedBundledResourcesAreNeverMigrated(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("kits.yml"), "custom: true\n");
        ResourceMigrator.migrate(plugin(dir, "custom: false\n"), "kits.yml");

        assertTrue(YamlConfiguration.loadConfiguration(dir.resolve("kits.yml").toFile()).getBoolean("custom"));
    }

    @Test
    void missingFileIsNotTouched(@TempDir Path dir) {
        ResourceMigrator.migrate(plugin(dir, "file-version: 2\n"), "messages.yml");
        assertFalse(Files.exists(dir.resolve("messages.yml")));
    }
}
