package me.tasfiq.eggholder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

class EggRulesTest {

    @Test
    void everyContainerButThePlayersOwnCountsAsStorage() {
        InventoryType[] types = null;
        try {
            types = InventoryType.values();
        } catch (Throwable registryNeedsServer) {
            // Newer Paper builds initialise registries in static init; nothing to test without a server.
        }
        assumeTrue(types != null, "InventoryType needs a running server on this Paper version");
        for (InventoryType type : types) {
            Inventory inventory = mock(Inventory.class);
            when(inventory.getType()).thenReturn(type);
            boolean own = type == InventoryType.CRAFTING || type == InventoryType.CREATIVE || type == InventoryType.PLAYER;
            assertEquals(!own, EggHolderService.isForeignInventory(inventory), type.name());
        }
        assertFalse(EggHolderService.isForeignInventory(null));
    }

    @Test
    void bundlesAreRecognisedSoTheyCannotSwallowTheEgg() {
        ItemStack bundle;
        ItemStack egg;
        try {
            bundle = mock(ItemStack.class);
            when(bundle.getType()).thenReturn(Material.BUNDLE);
            egg = mock(ItemStack.class);
            when(egg.getType()).thenReturn(Material.DRAGON_EGG);
        } catch (Throwable registryNeedsServer) {
            assumeTrue(false, "Material needs a running server on this Paper version");
            return;
        }
        assertTrue(EggHolderService.isBundle(bundle));
        assertFalse(EggHolderService.isBundle(egg));
        assertFalse(EggHolderService.isBundle(null));
    }

    @Test
    void dragonBreathParticleUsesTheDataTypeOfTheRunningVersion() {
        World world = mock(World.class);
        Location location = mock(Location.class);

        TextUtil.spawnParticle(world, Particle.DRAGON_BREATH, location, 4, 0.1D, 0.1D, 0.1D, 0.0D);

        if (Particle.DRAGON_BREATH.getDataType() == Float.class) {
            verify(world).spawnParticle(Particle.DRAGON_BREATH, location, 4, 0.1D, 0.1D, 0.1D, 0.0D, 1.0F);
        } else {
            verify(world).spawnParticle(Particle.DRAGON_BREATH, location, 4, 0.1D, 0.1D, 0.1D, 0.0D);
            verify(world, never()).spawnParticle(any(Particle.class), any(Location.class), anyInt(), anyDouble(), anyDouble(), anyDouble(), anyDouble(), any(Float.class));
        }
    }
}
