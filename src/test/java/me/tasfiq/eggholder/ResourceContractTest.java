package me.tasfiq.eggholder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class ResourceContractTest {

    private static final Set<String> CONFIGURATION_FILES = Set.of(
            "config.yml", "messages.yml", "kits.yml", "scoreboard.yml", "plugin.yml");

    @Test
    void bundledYamlResourcesParseAndAreNonEmpty() {
        for (String resource : CONFIGURATION_FILES) {
            YamlConfiguration yaml = load(resource);
            assertFalse(yaml.getKeys(true).isEmpty(), resource + " must not be empty");
        }
    }

    @Test
    void everyCommandPermissionIsDeclared() {
        YamlConfiguration plugin = load("plugin.yml");
        Set<String> declaredPermissions = plugin.getConfigurationSection("permissions").getKeys(true);
        for (String command : plugin.getConfigurationSection("commands").getKeys(false)) {
            String permission = plugin.getString("commands." + command + ".permission");
            if (permission != null) {
                assertTrue(declaredPermissions.contains(permission),
                        "Command /" + command + " references undeclared permission " + permission);
            }
        }
    }

    @Test
    void defaultKitDefinitionsHaveTheRequiredStructure() {
        YamlConfiguration kits = load("kits.yml");
        assertNotNull(kits.getConfigurationSection("kits"));
        assertFalse(kits.getConfigurationSection("kits").getKeys(false).isEmpty());
        for (String kit : kits.getConfigurationSection("kits").getKeys(false)) {
            assertNotNull(kits.getString("kits." + kit + ".icon"), kit + " needs an icon");
            assertNotNull(kits.getConfigurationSection("kits." + kit + ".items"), kit + " needs an items section");
            assertFalse(kits.getConfigurationSection("kits." + kit + ".items").getKeys(false).isEmpty(),
                    kit + " needs at least one item");
        }
    }

    @Test
    void optionalNewGearUsesSensibleOlderVersionFallbacks() {
        Material spear = TextUtil.parseCompatibleMaterial("NETHERITE_SPEAR");
        Material mace = TextUtil.parseCompatibleMaterial("MACE");

        assertTrue(spear != null && Set.of("trident", "netherite_spear").contains(spear.getKey().getKey()));
        assertTrue(mace != null && Set.of("netherite_axe", "mace").contains(mace.getKey().getKey()));
        assertNull(TextUtil.parseCompatibleMaterial("NOT_A_REAL_MATERIAL"));
    }

    @Test
    void legacyChainSchematicStatesMapToIronChainOnModernServers() {
        assertEquals(
                "minecraft:iron_chain[axis=y,waterlogged=false]",
                SpongeSchematic.renamedLegacyBlockState("minecraft:chain[axis=y,waterlogged=false]")
        );
        assertEquals("iron_chain", SpongeSchematic.renamedLegacyBlockState("chain"));
        assertNull(SpongeSchematic.renamedLegacyBlockState("minecraft:iron_chain[axis=x]"));
    }

    @Test
    void teleporterFeedbackMessagesAreConfigured() {
        YamlConfiguration messages = load("messages.yml");
        assertNotNull(messages.getString("teleporter-teleported"));
        assertNotNull(messages.getString("teleporter-failed"));
    }

    @Test
    void eggProtectionResourcesAreConfigured() {
        YamlConfiguration messages = load("messages.yml");
        for (String key : Set.of("egg-lost", "egg-lost-title", "egg-lost-subtitle", "egg-storage-blocked")) {
            assertNotNull(messages.getString(key), "Missing message " + key);
        }
        assertTrue(load("config.yml").getBoolean("systems.protect-dragon-egg", false));
    }

    @Test
    void migratedResourcesDeclareVersionAndMessagesRender() {
        YamlConfiguration messages = load("messages.yml");
        assertTrue(messages.getInt("file-version", 0) >= 2, "messages.yml needs file-version");
        assertTrue(load("scoreboard.yml").getInt("file-version", 0) >= 2, "scoreboard.yml needs file-version");
        for (String key : messages.getKeys(false)) {
            if (key.equals("file-version")) {
                continue;
            }
            String value = messages.getString(key);
            assertNotNull(value, "Message " + key + " must be text");
            assertFalse(value.isBlank(), "Message " + key + " must not be blank");
            // Must be convertible by the same pipeline the plugin uses at runtime.
            TextUtil.component(value.replace("%", ""));
        }
    }

    @Test
    void supplyDropModelsAreWellFormed() {
        for (String model : Set.of("crate", "airdrop")) {
            YamlConfiguration yaml = load("supply-drop-models/" + model + ".yml");
            assertEquals(3, yaml.getList("anchor").size(), model + " needs a 3 value anchor");
            var parts = yaml.getMapList("parts");
            assertFalse(parts.isEmpty(), model + " has no parts");
            for (var part : parts) {
                assertTrue(part.get("block").toString().startsWith("minecraft:"));
                assertEquals(16, ((java.util.List<?>) part.get("matrix")).size());
            }
        }
    }

    private YamlConfiguration load(String name) {
        InputStream stream = getClass().getClassLoader().getResourceAsStream(name);
        assertNotNull(stream, "Missing bundled resource " + name);
        try (InputStream input = stream) {
            String source = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(source);
            return yaml;
        } catch (Exception exception) {
            throw new AssertionError("Could not parse " + name, exception);
        }
    }

    @Test
    void chaosEventMessagesExistForEveryEvent() {
        YamlConfiguration messages = load("messages.yml");
        for (AttributeEventService.ChaosEvent event : AttributeEventService.ChaosEvent.values()) {
            String base = "chaos-" + event.id();
            assertTrue(messages.isString(base), base);
            assertTrue(messages.isString(base + "-title"), base + "-title");
            assertTrue(messages.isString(base + "-subtitle"), base + "-subtitle");
        }
        assertTrue(messages.isString("chaos-ended"));
    }

    @Test
    void bundledModelBlockStatesAreValidAfterNormalising() {
        java.util.regex.Pattern valid = java.util.regex.Pattern.compile(
                "^[a-z0-9_]+:[a-z0-9_/]+(\\[[a-z_]+=[a-z0-9_]+(,[a-z_]+=[a-z0-9_]+)*\\])?$");
        for (String model : new String[] {"crate", "airdrop"}) {
            YamlConfiguration yaml = load("supply-drop-models/" + model + ".yml");
            for (var part : yaml.getMapList("parts")) {
                String block = SupplyDropModel.normalizeBlockState(String.valueOf(part.get("block")));
                assertTrue(valid.matcher(block).matches(), model + ": " + block);
            }
        }
    }

    @Test
    void blockStateNormalisingKeepsTheNamespaceColon() {
        assertEquals("minecraft:iron_trapdoor[facing=east,half=bottom]",
                SupplyDropModel.normalizeBlockState("minecraft:iron_trapdoor[facing:east,half:bottom]"));
        assertEquals("minecraft:stone", SupplyDropModel.normalizeBlockState("minecraft:stone"));
        assertEquals("minecraft:chest[facing=north]", SupplyDropModel.normalizeBlockState("minecraft:chest[facing=north]"));
    }
}
