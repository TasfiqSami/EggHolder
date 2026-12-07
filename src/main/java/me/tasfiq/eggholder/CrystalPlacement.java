package me.tasfiq.eggholder;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

/**
 * Puts an End Crystal exactly where a real one would stand: centred on its block, resting on a solid block, with
 * room above. Anchors from schematics or config can be a block off, floating, or buried; this corrects them.
 */
final class CrystalPlacement {

    private static final int SEARCH_UP = 3;
    private static final int SEARCH_DOWN = 8;

    private CrystalPlacement() {
    }

    static Location snap(Location wanted) {
        World world = wanted.getWorld();
        if (world == null) {
            return wanted.clone();
        }
        int blockX = wanted.getBlockX();
        int blockZ = wanted.getBlockZ();
        double x = blockX + 0.5D;
        double z = blockZ + 0.5D;
        world.getChunkAt(blockX >> 4, blockZ >> 4).load();
        int startY = (int) Math.floor(wanted.getY());

        // Nearest valid resting spot first: the requested height, then up, then down.
        for (int offset = 0; offset <= Math.max(SEARCH_UP, SEARCH_DOWN); offset++) {
            if (offset <= SEARCH_UP) {
                Location up = candidate(world, blockX, startY + offset, blockZ, x, z);
                if (up != null) {
                    return up;
                }
            }
            if (offset > 0 && offset <= SEARCH_DOWN) {
                Location down = candidate(world, blockX, startY - offset, blockZ, x, z);
                if (down != null) {
                    return down;
                }
            }
        }
        return new Location(world, x, wanted.getY(), z);
    }

    private static Location candidate(World world, int blockX, int crystalY, int blockZ, double x, double z) {
        if (crystalY - 1 < world.getMinHeight() || crystalY + 2 > world.getMaxHeight()) {
            return null;
        }
        Block support = world.getBlockAt(blockX, crystalY - 1, blockZ);
        if (!support.getType().isSolid() || support.isLiquid()) {
            return null;
        }
        if (!clear(world.getBlockAt(blockX, crystalY, blockZ)) || !clear(world.getBlockAt(blockX, crystalY + 1, blockZ))) {
            return null;
        }
        return new Location(world, x, crystalY, z);
    }

    private static boolean clear(Block block) {
        Material type = block.getType();
        return type.isAir() || type == Material.FIRE || type == Material.SOUL_FIRE || type == Material.LIGHT;
    }
}
