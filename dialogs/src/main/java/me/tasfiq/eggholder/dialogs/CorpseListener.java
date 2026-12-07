package me.tasfiq.eggholder.dialogs;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import io.papermc.paper.datacomponent.item.ResolvableProfile;

/**
 * Leaves a short-lived "dead body" where a player died: a Mannequin wearing their skin and armour, lying or falling
 * depending on how they died, with the killing weapon stuck in the chest. The body is never saved and never drops items.
 */
final class CorpseListener implements Listener {

    private final JavaPlugin plugin;
    private final List<Entity> bodies = new ArrayList<>();

    CorpseListener(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        if (!plugin.getConfig().getBoolean("corpses.enabled", true)) {
            return;
        }
        Player dead = event.getEntity();
        World world = dead.getWorld();
        if (plugin.getConfig().getBoolean("corpses.only-in-end", true) && world.getEnvironment() != World.Environment.THE_END) {
            return;
        }
        Location where = dead.getLocation();
        Player killer = dead.getKiller();
        EntityDamageEvent.DamageCause cause = dead.getLastDamageCause() == null ? null : dead.getLastDamageCause().getCause();
        ItemStack weapon = killer == null ? null : weaponOf(killer.getInventory().getItemInMainHand());

        Pose wanted;
        if (weapon != null) {
            wanted = Pose.SLEEPING;
        } else if (cause == EntityDamageEvent.DamageCause.FALL) {
            wanted = Pose.FALL_FLYING;
        } else {
            wanted = Pose.SWIMMING;
        }
        Set<Pose> valid = Mannequin.validPoses();
        Pose pose = valid.contains(wanted) ? wanted : Pose.STANDING;

        ItemStack[] armour = copyArmour(dead.getInventory());
        Mannequin body = world.spawn(where, Mannequin.class, mannequin -> {
            mannequin.setProfile(ResolvableProfile.resolvableProfile().uuid(dead.getUniqueId()).name(dead.getName()).build());
            mannequin.setImmovable(true);
            mannequin.setInvulnerable(true);
            mannequin.setPersistent(false);
            mannequin.setSilent(true);
            mannequin.customName(Component.text("☠ " + dead.getName(), NamedTextColor.RED));
            mannequin.setCustomNameVisible(true);
            mannequin.setDescription(Component.text(shortCause(killer, cause), NamedTextColor.GRAY));
            mannequin.setPose(pose, true);
            EntityEquipment equipment = mannequin.getEquipment();
            equipment.setHelmet(armour[3]);
            equipment.setChestplate(armour[2]);
            equipment.setLeggings(armour[1]);
            equipment.setBoots(armour[0]);
            mannequin.addScoreboardTag("eggholder_corpse");
        });
        bodies.add(body);

        if (weapon != null) {
            Location chest = where.clone().add(0, 0.55, 0);
            ItemDisplay sword = world.spawn(chest, ItemDisplay.class, display -> {
                display.setItemStack(weapon);
                display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                display.setPersistent(false);
                // Rotate the item sprite so the blade points down into the body.
                display.setTransformation(new Transformation(
                        new Vector3f(0, 0.25f, 0),
                        new Quaternionf(new AxisAngle4f((float) Math.toRadians(-135), 0, 0, 1)),
                        new Vector3f(1.2f, 1.2f, 1.2f),
                        new Quaternionf()));
                display.addScoreboardTag("eggholder_corpse");
            });
            bodies.add(sword);
        }

        long ticks = Math.max(5, plugin.getConfig().getInt("corpses.lifetime-seconds", 90)) * 20L;
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            body.remove();
            if (weapon != null) {
                bodies.stream().filter(e -> e instanceof ItemDisplay && e.getLocation().distanceSquared(where) < 4).forEach(Entity::remove);
            }
            bodies.removeIf(e -> !e.isValid());
        }, ticks);
    }

    void removeAll() {
        for (Entity entity : bodies) {
            entity.remove();
        }
        bodies.clear();
    }

    private static ItemStack[] copyArmour(PlayerInventory inventory) {
        ItemStack[] source = inventory.getArmorContents();
        ItemStack[] copy = new ItemStack[4];
        for (int i = 0; i < 4; i++) {
            copy[i] = source[i] == null ? null : source[i].clone();
        }
        return copy;
    }

    private static ItemStack weaponOf(ItemStack held) {
        if (held == null || held.getType().isAir()) {
            return null;
        }
        String name = held.getType().name().toUpperCase(Locale.ROOT);
        if (name.endsWith("_SWORD") || name.endsWith("_AXE") || name.endsWith("_SPEAR") || name.equals("TRIDENT") || name.equals("MACE")) {
            ItemStack one = held.clone();
            one.setAmount(1);
            return one;
        }
        return null;
    }

    private static String shortCause(Player killer, EntityDamageEvent.DamageCause cause) {
        if (killer != null) {
            return "Slain by " + killer.getName();
        }
        if (cause == null) {
            return "Died";
        }
        return switch (cause) {
            case FALL -> "Fell to their death";
            case VOID -> "Fell into the void";
            case FIRE, FIRE_TICK, LAVA, HOT_FLOOR -> "Burned to death";
            case DROWNING -> "Drowned";
            case ENTITY_EXPLOSION, BLOCK_EXPLOSION -> "Blown up";
            case ENTITY_ATTACK, ENTITY_SWEEP_ATTACK, PROJECTILE -> "Killed in combat";
            default -> "Died";
        };
    }
}
