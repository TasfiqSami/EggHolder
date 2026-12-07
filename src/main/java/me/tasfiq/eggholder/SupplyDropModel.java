package me.tasfiq.eggholder;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.java.JavaPlugin;
import org.joml.Matrix4f;

/**
 * Bundled BDEngine supply drop models rendered with block displays.
 *
 * <p>Each part keeps its BDEngine 4x4 row-major matrix. The translation is applied through the entity
 * location (so culling and teleport smoothing work) and the remaining 3x3 part goes through
 * {@link BlockDisplay#setTransformationMatrix(Matrix4f)}, which decomposes it exactly like
 * {@code /summon} does for the original BDEngine command.</p>
 */
final class SupplyDropModel {
    static final String DEFAULT_MODEL = "crate";

    private final List<Part> parts;
    private final float anchorX;
    private final float anchorY;
    private final float anchorZ;

    private SupplyDropModel(List<Part> parts, float anchorX, float anchorY, float anchorZ) {
        this.parts = List.copyOf(parts);
        this.anchorX = anchorX;
        this.anchorY = anchorY;
        this.anchorZ = anchorZ;
    }

    /** Loads a bundled model by name (crate or airdrop); unknown names fall back to the crate. */
    static SupplyDropModel load(JavaPlugin plugin, String name) throws IOException {
        String safeName = name == null ? DEFAULT_MODEL : name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        InputStream input = plugin.getResource("supply-drop-models/" + safeName + ".yml");
        if (input == null) {
            input = plugin.getResource("supply-drop-models/" + DEFAULT_MODEL + ".yml");
        }
        if (input == null) {
            throw new IOException("Bundled supply drop model is missing");
        }
        try (InputStream stream = input) {
            return parse(YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8)));
        }
    }

    static SupplyDropModel parse(YamlConfiguration yaml) throws IOException {
        List<?> anchor = yaml.getList("anchor");
        float[] anchorValues = new float[3];
        if (anchor != null && anchor.size() == 3) {
            for (int index = 0; index < 3; index++) {
                if (anchor.get(index) instanceof Number number) {
                    anchorValues[index] = number.floatValue();
                }
            }
        }
        List<Part> parts = new ArrayList<>();
        for (var section : yaml.getMapList("parts")) {
            Object blockValue = section.get("block");
            Object matrixValue = section.get("matrix");
            if (blockValue == null || !(matrixValue instanceof List<?> values) || values.size() != 16) {
                throw new IOException("Invalid supply drop model part");
            }
            BlockData data;
            String blockText = normalizeBlockState(blockValue.toString());
            try {
                data = Bukkit.createBlockData(blockText);
            } catch (IllegalArgumentException exception) {
                // A wrong property should not lose the whole part: fall back to the block's default state.
                try {
                    data = Bukkit.createBlockData(blockText.contains("[") ? blockText.substring(0, blockText.indexOf('[')) : blockText);
                } catch (IllegalArgumentException unknown) {
                    throw new IOException("Unknown block in supply drop model: " + blockValue, unknown);
                }
            }
            float[] matrix = new float[16];
            for (int index = 0; index < 16; index++) {
                if (!(values.get(index) instanceof Number number)) {
                    throw new IOException("Invalid transform value in supply drop model");
                }
                matrix[index] = number.floatValue();
            }
            boolean parachute = Boolean.TRUE.equals(section.get("parachute"));
            parts.add(new Part(data, matrix, parachute));
        }
        if (parts.isEmpty()) {
            throw new IOException("Supply drop model contains no parts");
        }
        return new SupplyDropModel(parts, anchorValues[0], anchorValues[1], anchorValues[2]);
    }

    /**
     * BDEngine exports write block states as {@code facing:east}; Minecraft needs {@code facing=east}.
     * Only the part inside the brackets is changed, so the namespace colon in {@code minecraft:stone} is left alone.
     */
    static String normalizeBlockState(String text) {
        String trimmed = text.trim();
        int open = trimmed.indexOf('[');
        if (open < 0) {
            return trimmed;
        }
        return trimmed.substring(0, open) + trimmed.substring(open).replace(':', '=');
    }

    /** A single plain block, used when a bundled model cannot be loaded so the plugin can still start. */
    static SupplyDropModel fallback() {
        float[] identity = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        return new SupplyDropModel(List.of(new Part(Bukkit.createBlockData(org.bukkit.Material.CHEST), identity, false)), 0.5F, 0.0F, 0.5F);
    }

    int partCount() {
        return parts.size();
    }

    /** Spawns every part; origin is the center of the floor the crate should stand on. */
    List<UUID> spawn(World world, Location origin, int teleportDuration) {
        List<UUID> spawned = new ArrayList<>(parts.size());
        try {
            for (Part part : parts) {
                BlockDisplay display = world.spawn(location(part, origin), BlockDisplay.class, entity -> {
                    entity.setPersistent(false);
                    entity.setInvulnerable(true);
                    entity.setGravity(false);
                    entity.setBlock(part.block());
                    entity.setBillboard(Display.Billboard.FIXED);
                    entity.setInterpolationDuration(0);
                    entity.setTeleportDuration(Math.max(0, Math.min(59, teleportDuration)));
                    entity.setViewRange(2.0F);
                    entity.setTransformationMatrix(part.rotationScale());
                });
                spawned.add(display.getUniqueId());
            }
            return List.copyOf(spawned);
        } catch (RuntimeException exception) {
            remove(spawned);
            throw exception;
        }
    }

    /** Moves the full falling model; returns false if any part vanished (chunk unloaded, killed). */
    boolean move(List<UUID> entities, Location origin) {
        if (entities.size() != parts.size()) {
            return false;
        }
        for (int index = 0; index < entities.size(); index++) {
            Entity entity = Bukkit.getEntity(entities.get(index));
            if (!(entity instanceof BlockDisplay display) || !display.isValid()) {
                return false;
            }
            display.teleport(location(parts.get(index), origin));
        }
        return true;
    }

    /** Snaps every part to the exact landing position without interpolation. */
    void settle(List<UUID> entities, Location origin) {
        for (int index = 0; index < Math.min(entities.size(), parts.size()); index++) {
            if (Bukkit.getEntity(entities.get(index)) instanceof BlockDisplay display && display.isValid()) {
                display.setTeleportDuration(0);
                display.teleport(location(parts.get(index), origin));
            }
        }
    }

    /** Removes the parachute parts and returns the ids of the parts that remain. */
    List<UUID> removeParachute(List<UUID> entities) {
        List<UUID> remaining = new ArrayList<>();
        for (int index = 0; index < entities.size() && index < parts.size(); index++) {
            if (parts.get(index).parachute()) {
                Entity entity = Bukkit.getEntity(entities.get(index));
                if (entity != null) {
                    entity.remove();
                }
            } else {
                remaining.add(entities.get(index));
            }
        }
        return List.copyOf(remaining);
    }

    void remove(List<UUID> entities) {
        for (UUID id : entities) {
            Entity entity = Bukkit.getEntity(id);
            if (entity != null) {
                entity.remove();
            }
        }
    }

    private Location location(Part part, Location origin) {
        float[] m = part.matrix();
        return origin.clone().add(m[3] - anchorX, m[7] - anchorY, m[11] - anchorZ);
    }

    private record Part(BlockData block, float[] matrix, boolean parachute) {
        private Matrix4f rotationScale() {
            float[] r = matrix;
            return new Matrix4f(
                    r[0], r[4], r[8], 0.0F,
                    r[1], r[5], r[9], 0.0F,
                    r[2], r[6], r[10], 0.0F,
                    0.0F, 0.0F, 0.0F, 1.0F);
        }
    }
}
