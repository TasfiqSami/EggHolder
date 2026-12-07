package me.tasfiq.eggholder.dialogs;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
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
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Leaves a short-lived "dead body" where a player died in the End: a Mannequin wearing their skin and armour, resting on
 * the real ground, lying or falling depending on how they died, with the killing weapon stuck in the chest, a blood pool
 * and a one-line cause of death. Nothing is ever saved, nothing drops, and bodies are capped and cleaned up on a timer.
 */
final class CorpseListener implements Listener {

    private static final String TAG = "eggholder_corpse";
    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final JavaPlugin plugin;
    private final Map<UUID, Body> bodiesByPlayer = new HashMap<>();
    private final Deque<Body> order = new ArrayDeque<>();

    CorpseListener(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** Everything that makes up one body, so it is always removed together. */
    private final class Body {
        final UUID owner;
        final String name;
        final String cause;
        final long diedAt = System.currentTimeMillis();
        final List<UUID> parts = new ArrayList<>();
        UUID mannequin;
        Location where;
        BukkitTask expiry;

        Body(UUID owner, String name, String cause) {
            this.owner = owner;
            this.name = name;
            this.cause = cause;
        }

        void remove(boolean poof) {
            if (expiry != null) {
                expiry.cancel();
            }
            if (poof && where != null && where.getWorld() != null) {
                where.getWorld().spawnParticle(Particle.CLOUD, where.clone().add(0, 0.4, 0), 12, 0.35, 0.2, 0.35, 0.01);
            }
            for (UUID id : parts) {
                Entity entity = plugin.getServer().getEntity(id);
                if (entity != null) {
                    entity.remove();
                }
            }
            parts.clear();
        }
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
        Location ground = findGround(dead.getLocation());
        if (ground == null) {
            return; // Died over the void or in open air far from any floor: nothing sensible to show.
        }

        Player killer = dead.getKiller();
        EntityDamageEvent.DamageCause cause = dead.getLastDamageCause() == null ? null : dead.getLastDamageCause().getCause();
        ItemStack weapon = killer == null || !plugin.getConfig().getBoolean("corpses.show-weapon", true)
                ? null : weaponOf(killer.getInventory().getItemInMainHand());
        boolean carriedEgg = event.getDrops().stream().anyMatch(item -> item != null && item.getType() == Material.DRAGON_EGG);

        Pose wanted = poseFor(weapon != null, cause);
        Set<Pose> valid = Mannequin.validPoses();
        Pose pose = valid.contains(wanted) ? wanted : (valid.contains(Pose.SWIMMING) ? Pose.SWIMMING : Pose.STANDING);

        // The body falls away from the attacker; otherwise it keeps the way the victim was facing.
        float yaw = killer != null ? killer.getLocation().getYaw() : dead.getLocation().getYaw();
        ground.setYaw(yaw);
        ground.setPitch(0);

        forget(dead.getUniqueId(), false);
        Body body = new Body(dead.getUniqueId(), dead.getName(), shortCause(killer, cause));
        body.where = ground.clone();

        ItemStack[] armour = copyArmour(dead.getInventory());
        Mannequin mannequin = world.spawn(ground, Mannequin.class, entity -> {
            entity.setProfile(ResolvableProfile.resolvableProfile().uuid(dead.getUniqueId()).name(dead.getName()).build());
            entity.setImmovable(true);
            entity.setInvulnerable(true);
            entity.setPersistent(false);
            entity.setSilent(true);
            entity.setCollidable(false);
            entity.customName(MINI.deserialize("<#F87171>☠ <gradient:#F87171:#FCA5A5><name></gradient>", Placeholder.unparsed("name", dead.getName())));
            entity.setCustomNameVisible(plugin.getConfig().getBoolean("corpses.show-name", true));
            entity.setDescription(MINI.deserialize(carriedEgg
                    ? "<#F5C451>Carried the Dragon Egg <#64748B>· <#A3AEC2><cause>"
                    : "<#A3AEC2><cause>", Placeholder.unparsed("cause", body.cause)));
            entity.setPose(pose, true);
            EntityEquipment equipment = entity.getEquipment();
            equipment.setHelmet(armour[3]);
            equipment.setChestplate(armour[2]);
            equipment.setLeggings(armour[1]);
            equipment.setBoots(armour[0]);
            entity.addScoreboardTag(TAG);
        });
        body.mannequin = mannequin.getUniqueId();
        body.parts.add(mannequin.getUniqueId());

        if (plugin.getConfig().getBoolean("corpses.blood", true)) {
            spawnBloodPool(world, ground, body);
            world.spawnParticle(Particle.BLOCK, ground.clone().add(0, 0.3, 0), 30, 0.3, 0.15, 0.3, Material.REDSTONE_BLOCK.createBlockData());
        }
        if (weapon != null) {
            spawnWeapon(world, ground, yaw, weapon, body);
        }

        bodiesByPlayer.put(dead.getUniqueId(), body);
        order.addLast(body);
        int max = Math.max(1, plugin.getConfig().getInt("corpses.max-bodies", 24));
        while (order.size() > max) {
            Body oldest = order.pollFirst();
            if (oldest != null) {
                bodiesByPlayer.remove(oldest.owner, oldest);
                oldest.remove(true);
            }
        }
        long ticks = Math.max(5, plugin.getConfig().getInt("corpses.lifetime-seconds", 120)) * 20L;
        body.expiry = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            order.remove(body);
            bodiesByPlayer.remove(body.owner, body);
            body.remove(true);
        }, ticks);
    }

    /** Right-click a body to read who it was and how long ago they fell. */
    @EventHandler(ignoreCancelled = true)
    public void onInspect(PlayerInteractEntityEvent event) {
        Entity clicked = event.getRightClicked();
        if (!clicked.getScoreboardTags().contains(TAG)) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND
                || !plugin.getConfig().getBoolean("corpses.inspect", true)) {
            return;
        }
        for (Body body : order) {
            if (clicked.getUniqueId().equals(body.mannequin)) {
                long seconds = Math.max(0, (System.currentTimeMillis() - body.diedAt) / 1000L);
                event.getPlayer().sendActionBar(MINI.deserialize(
                        "<#F87171>☠ <#F1F5F9><name> <#64748B>· <#A3AEC2><cause> <#64748B>· <#A3AEC2><time> ago",
                        Placeholder.unparsed("name", body.name),
                        Placeholder.unparsed("cause", body.cause),
                        Placeholder.unparsed("time", seconds >= 60 ? (seconds / 60) + "m " + (seconds % 60) + "s" : seconds + "s")));
                return;
            }
        }
    }

    void removeAll() {
        for (Body body : new ArrayList<>(order)) {
            body.remove(false);
        }
        order.clear();
        bodiesByPlayer.clear();
    }

    private void forget(UUID player, boolean poof) {
        Body previous = bodiesByPlayer.remove(player);
        if (previous != null) {
            order.remove(previous);
            previous.remove(poof);
        }
    }

    /** First solid floor within 8 blocks below the death spot, or null (void). */
    private static Location findGround(Location death) {
        World world = death.getWorld();
        Location from = death.clone().add(0, 0.6, 0);
        RayTraceResult hit = world.rayTraceBlocks(from, new Vector(0, -1, 0), 9, FluidCollisionMode.NEVER, true);
        if (hit == null || hit.getHitPosition() == null) {
            return null;
        }
        return new Location(world, death.getX(), hit.getHitPosition().getY(), death.getZ());
    }

    private static Pose poseFor(boolean slainByWeapon, EntityDamageEvent.DamageCause cause) {
        if (slainByWeapon) {
            return Pose.SLEEPING; // On the back, weapon in the chest.
        }
        if (cause == null) {
            return Pose.SWIMMING;
        }
        return switch (cause) {
            case FALL -> Pose.FALL_FLYING; // Crashed down, face first.
            case FIRE, FIRE_TICK, LAVA, HOT_FLOOR -> Pose.SNEAKING; // Curled up.
            case PROJECTILE, ENTITY_ATTACK, ENTITY_SWEEP_ATTACK -> Pose.SNEAKING; // Slumped.
            default -> Pose.SWIMMING; // Sprawled face down.
        };
    }

    private void spawnBloodPool(World world, Location ground, Body body) {
        BlockDisplay pool = world.spawn(ground.clone().add(0, 0.005, 0), BlockDisplay.class, display -> {
            display.setBlock(Material.NETHER_WART_BLOCK.createBlockData());
            display.setPersistent(false);
            display.setInvulnerable(true);
            display.setGravity(false);
            display.setViewRange(0.6F);
            display.setTransformation(new Transformation(
                    new Vector3f(-0.7F, 0.0F, -0.5F),
                    new Quaternionf(),
                    new Vector3f(1.4F, 0.015F, 1.0F),
                    new Quaternionf()));
            display.addScoreboardTag(TAG);
        });
        body.parts.add(pool.getUniqueId());
    }

    /**
     * The weapon is drawn twice, at right angles, so the flat sprite is visible from every side, with the blade
     * pointing down into the chest.
     */
    private void spawnWeapon(World world, Location ground, float yaw, ItemStack weapon, Body body) {
        for (int index = 0; index < 2; index++) {
            Location at = ground.clone().add(0, 0.62, 0);
            at.setYaw(yaw + index * 90.0F);
            ItemDisplay display = world.spawn(at, ItemDisplay.class, entity -> {
                entity.setItemStack(weapon);
                entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                entity.setPersistent(false);
                entity.setInvulnerable(true);
                entity.setGravity(false);
                entity.setViewRange(0.6F);
                entity.setTransformation(new Transformation(
                        new Vector3f(0.0F, 0.18F, 0.0F),
                        new Quaternionf(new AxisAngle4f((float) Math.toRadians(-135), 0, 0, 1)),
                        new Vector3f(1.25F, 1.25F, 1.25F),
                        new Quaternionf()));
                entity.addScoreboardTag(TAG);
            });
            body.parts.add(display.getUniqueId());
        }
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
