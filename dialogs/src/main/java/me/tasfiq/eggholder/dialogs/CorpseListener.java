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
import org.bukkit.Color;
import org.bukkit.EntityEffect;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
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
 * Leaves an animated "dead body" where a player died in the End.
 *
 * <p>Sequence: the Mannequin (player skin and armour) flinches standing, drops into a pose that matches the death, the
 * killing weapon plunges into the chest with an impact, a blood pool spreads, and a floating label scales in. While it
 * lasts there are drifting soul particles (and a slowly spinning egg if they carried the Dragon Egg); in the last
 * seconds everything fades before the body is removed. Nothing is saved, nothing drops, and bodies are capped.</p>
 */
final class CorpseListener implements Listener {

    private static final String TAG = "eggholder_corpse";
    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final Transformation BLOOD_FULL = new Transformation(
            new Vector3f(-0.7F, 0.0F, -0.5F), new Quaternionf(), new Vector3f(1.4F, 0.015F, 1.0F), new Quaternionf());
    private static final Transformation BLOOD_SEED = new Transformation(
            new Vector3f(-0.05F, 0.0F, -0.05F), new Quaternionf(), new Vector3f(0.1F, 0.015F, 0.1F), new Quaternionf());
    private static final float WEAPON_ANGLE = (float) Math.toRadians(-135);

    private final JavaPlugin plugin;
    private final Map<UUID, Body> bodiesByPlayer = new HashMap<>();
    private final Deque<Body> order = new ArrayDeque<>();
    private BukkitTask ticker;
    private int tickCount;

    CorpseListener(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** Everything that makes up one body, so it is always removed together. */
    private static final class Body {
        final UUID owner;
        final String name;
        final String cause;
        final boolean carriedEgg;
        final long diedAt = System.currentTimeMillis();
        long expiresAt;
        final List<Entity> parts = new ArrayList<>();
        final List<ItemDisplay> weapons = new ArrayList<>();
        Mannequin mannequin;
        TextDisplay label;
        BlockDisplay blood;
        ItemDisplay egg;
        Location where;
        boolean alive = true;
        boolean fading;
        float eggAngle;
        long nextSpinAt;

        Body(UUID owner, String name, String cause, boolean carriedEgg) {
            this.owner = owner;
            this.name = name;
            this.cause = cause;
            this.carriedEgg = carriedEgg;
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
        if (plugin.getConfig().getBoolean("corpses.only-during-match", true) && !matchRunning()) {
            return;
        }
        Location ground = findGround(dead.getLocation());
        if (ground == null) {
            return; // Died over the void or far from any floor: nothing sensible to show.
        }

        Player killer = dead.getKiller();
        EntityDamageEvent.DamageCause cause = dead.getLastDamageCause() == null ? null : dead.getLastDamageCause().getCause();
        ItemStack weapon = killer == null || !plugin.getConfig().getBoolean("corpses.show-weapon", true)
                ? null : weaponOf(killer.getInventory().getItemInMainHand());
        boolean carriedEgg = event.getDrops().stream().anyMatch(item -> item != null && item.getType() == Material.DRAGON_EGG);
        boolean animated = plugin.getConfig().getBoolean("corpses.animations", true);

        Pose wanted = poseFor(weapon != null, cause);
        Set<Pose> valid = Mannequin.validPoses();
        Pose finalPose = valid.contains(wanted) ? wanted : (valid.contains(Pose.SWIMMING) ? Pose.SWIMMING : Pose.STANDING);

        // The body falls away from the attacker; otherwise it keeps the way the victim was facing.
        float yaw = killer != null ? killer.getLocation().getYaw() : dead.getLocation().getYaw();
        ground.setYaw(yaw);
        ground.setPitch(0);

        forget(dead.getUniqueId());
        Body body = new Body(dead.getUniqueId(), dead.getName(), shortCause(killer, cause), carriedEgg);
        body.where = ground.clone();
        long lifetimeMs = Math.max(5, plugin.getConfig().getInt("corpses.lifetime-seconds", 120)) * 1000L;
        body.expiresAt = body.diedAt + lifetimeMs;

        ItemStack[] armour = copyArmour(dead.getInventory());
        body.mannequin = world.spawn(ground, Mannequin.class, entity -> {
            entity.setProfile(ResolvableProfile.resolvableProfile().uuid(dead.getUniqueId()).name(dead.getName()).build());
            entity.setImmovable(true);
            entity.setInvulnerable(true);
            entity.setPersistent(false);
            entity.setSilent(true);
            entity.setCollidable(false);
            entity.setCustomNameVisible(false);
            entity.setDescription(MINI.deserialize(carriedEgg
                    ? "<#F5C451>Carried the Dragon Egg <#64748B>· <#A3AEC2><cause>"
                    : "<#A3AEC2><cause>", Placeholder.unparsed("cause", body.cause)));
            entity.setPose(animated ? Pose.STANDING : finalPose, true);
            EntityEquipment equipment = entity.getEquipment();
            equipment.setHelmet(armour[3]);
            equipment.setChestplate(armour[2]);
            equipment.setLeggings(armour[1]);
            equipment.setBoots(armour[0]);
            entity.addScoreboardTag(TAG);
        });
        body.parts.add(body.mannequin);

        if (plugin.getConfig().getBoolean("corpses.show-name", true)) {
            spawnLabel(world, ground, body, animated);
        }

        bodiesByPlayer.put(dead.getUniqueId(), body);
        order.addLast(body);
        int max = Math.max(1, plugin.getConfig().getInt("corpses.max-bodies", 24));
        while (order.size() > max) {
            Body oldest = order.pollFirst();
            if (oldest != null) {
                bodiesByPlayer.remove(oldest.owner, oldest);
                oldest.alive = false;
                destroy(oldest, true);
            }
        }
        startTicker();

        if (!animated) {
            settle(world, ground, body, weapon, yaw, false);
            return;
        }
        // 0 ticks: flinch while still standing.
        body.mannequin.playEffect(EntityEffect.HURT);
        world.playSound(ground, Sound.ENTITY_PLAYER_HURT, 0.8F, 0.8F);
        // 6 ticks: drop into the final pose.
        later(body, 6, () -> {
            body.mannequin.setPose(finalPose, true);
            world.playSound(ground, Sound.ENTITY_PLAYER_BIG_FALL, 0.9F, 0.7F);
            world.spawnParticle(Particle.CLOUD, ground.clone().add(0, 0.2, 0), 14, 0.35, 0.05, 0.35, 0.02);
            settle(world, ground, body, weapon, yaw, true);
        });
    }

    /** Blood, weapon and egg once the body is on the ground. */
    private void settle(World world, Location ground, Body body, ItemStack weapon, float yaw, boolean animated) {
        if (plugin.getConfig().getBoolean("corpses.blood", true)) {
            spawnBloodPool(world, ground, body, animated);
            world.spawnParticle(Particle.BLOCK, ground.clone().add(0, 0.3, 0), 30, 0.3, 0.15, 0.3, Material.REDSTONE_BLOCK.createBlockData());
        }
        if (weapon != null) {
            spawnWeapon(world, ground, yaw, weapon, body, animated);
        }
        if (body.carriedEgg) {
            later(body, animated ? 16 : 0, () -> spawnEggOrbit(world, ground, body));
        }
    }

    /** Right-click a body to read who it was and how long ago they fell. */
    @EventHandler(ignoreCancelled = true)
    public void onInspect(PlayerInteractEntityEvent event) {
        Entity clicked = event.getRightClicked();
        if (!clicked.getScoreboardTags().contains(TAG)) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND || !plugin.getConfig().getBoolean("corpses.inspect", true)) {
            return;
        }
        for (Body body : order) {
            if (body.mannequin != null && clicked.getUniqueId().equals(body.mannequin.getUniqueId())) {
                long seconds = Math.max(0, (System.currentTimeMillis() - body.diedAt) / 1000L);
                Player viewer = event.getPlayer();
                viewer.sendActionBar(MINI.deserialize(
                        "<#F87171>☠ <#F1F5F9><name> <#64748B>· <#A3AEC2><cause> <#64748B>· <#A3AEC2><time> ago",
                        Placeholder.unparsed("name", body.name),
                        Placeholder.unparsed("cause", body.cause),
                        Placeholder.unparsed("time", seconds >= 60 ? (seconds / 60) + "m " + (seconds % 60) + "s" : seconds + "s")));
                viewer.playSound(viewer.getLocation(), Sound.BLOCK_SCULK_SENSOR_CLICKING, 0.6F, 0.8F);
                body.where.getWorld().spawnParticle(Particle.SOUL, body.where.clone().add(0, 0.5, 0), 6, 0.2, 0.2, 0.2, 0.02);
                return;
            }
        }
    }

    void removeAll() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
        for (Body body : new ArrayList<>(order)) {
            body.alive = false;
            destroy(body, false);
        }
        order.clear();
        bodiesByPlayer.clear();
    }

    private void forget(UUID player) {
        Body previous = bodiesByPlayer.remove(player);
        if (previous != null) {
            order.remove(previous);
            previous.alive = false;
            destroy(previous, false);
        }
    }

    // ---- ticking: ambience, egg spin, fade-out, expiry -------------------------------------------------------------

    private void startTicker() {
        if (ticker != null) {
            return;
        }
        ticker = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 4L, 4L);
    }

    private void tick() {
        tickCount++;
        long now = System.currentTimeMillis();
        if (plugin.getConfig().getBoolean("corpses.only-during-match", true) && tickCount % 5 == 0 && !matchRunning()) {
            // The match ended: let every body fade out instead of lingering.
            for (Body body : order) {
                body.expiresAt = Math.min(body.expiresAt, now + 3000L);
            }
        }
        for (Body body : new ArrayList<>(order)) {
            if (!body.alive) {
                continue;
            }
            long left = body.expiresAt - now;
            if (left <= 0) {
                order.remove(body);
                bodiesByPlayer.remove(body.owner, body);
                body.alive = false;
                destroy(body, true);
                continue;
            }
            if (!body.fading && left <= 3000L) {
                beginFade(body);
            }
            World world = body.where.getWorld();
            if (world == null) {
                continue;
            }
            if (tickCount % 3 == 0 && !body.fading) { // every ~0.6s: a soul wisp drifts up
                world.spawnParticle(Particle.SOUL, body.where.clone().add(0, 0.4, 0), 1, 0.25, 0.05, 0.25, 0.015);
            }
            if (body.carriedEgg && !body.fading && body.egg != null && body.egg.isValid()) {
                if (tickCount % 4 == 0) {
                    world.spawnParticle(Particle.END_ROD, body.where.clone().add(0, 1.4, 0), 1, 0.15, 0.1, 0.15, 0.005);
                }
                if (now >= body.nextSpinAt) {
                    body.eggAngle += (float) Math.toRadians(120);
                    body.egg.setInterpolationDelay(0);
                    body.egg.setInterpolationDuration(40);
                    body.egg.setTransformation(eggTransform(body.eggAngle));
                    body.nextSpinAt = now + 2000L;
                }
            }
        }
        if (order.isEmpty() && ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    private void beginFade(Body body) {
        body.fading = true;
        if (body.blood != null && body.blood.isValid()) {
            body.blood.setInterpolationDelay(0);
            body.blood.setInterpolationDuration(50);
            body.blood.setTransformation(BLOOD_SEED);
        }
        if (body.label != null && body.label.isValid()) {
            body.label.setInterpolationDelay(0);
            body.label.setInterpolationDuration(14);
            body.label.setTransformation(labelTransform(0.0F));
        }
        World world = body.where.getWorld();
        if (world != null) {
            world.spawnParticle(Particle.SOUL, body.where.clone().add(0, 0.5, 0), 10, 0.3, 0.1, 0.3, 0.04);
        }
    }

    // ---- entity construction ---------------------------------------------------------------------------------------

    private void spawnLabel(World world, Location ground, Body body, boolean animated) {
        Component text = MINI.deserialize(
                "<#F87171>☠ <gradient:#F87171:#FCA5A5><bold><name></bold></gradient>\n<#A3AEC2><cause>"
                        + (body.carriedEgg ? "\n<#F5C451>✦ Carried the Dragon Egg" : ""),
                Placeholder.unparsed("name", body.name),
                Placeholder.unparsed("cause", body.cause));
        body.label = world.spawn(ground.clone().add(0, 1.15, 0), TextDisplay.class, display -> {
            display.text(text);
            display.setBillboard(Display.Billboard.CENTER);
            display.setAlignment(TextDisplay.TextAlignment.CENTER);
            display.setBackgroundColor(Color.fromARGB(110, 12, 14, 24));
            display.setShadowed(true);
            display.setSeeThrough(false);
            display.setViewRange(0.7F);
            display.setPersistent(false);
            display.setInvulnerable(true);
            display.setGravity(false);
            display.setTransformation(labelTransform(animated ? 0.0F : 1.0F));
            display.addScoreboardTag(TAG);
        });
        body.parts.add(body.label);
        if (animated) {
            later(body, 2, () -> {
                body.label.setInterpolationDelay(0);
                body.label.setInterpolationDuration(10);
                body.label.setTransformation(labelTransform(1.0F));
            });
        }
    }

    private void spawnBloodPool(World world, Location ground, Body body, boolean animated) {
        body.blood = world.spawn(ground.clone().add(0, 0.005, 0), BlockDisplay.class, display -> {
            display.setBlock(Material.NETHER_WART_BLOCK.createBlockData());
            display.setPersistent(false);
            display.setInvulnerable(true);
            display.setGravity(false);
            display.setViewRange(0.6F);
            display.setTransformation(animated ? BLOOD_SEED : BLOOD_FULL);
            display.addScoreboardTag(TAG);
        });
        body.parts.add(body.blood);
        if (animated) {
            later(body, 2, () -> {
                body.blood.setInterpolationDelay(0);
                body.blood.setInterpolationDuration(50); // the pool spreads over ~2.5s
                body.blood.setTransformation(BLOOD_FULL);
            });
        }
    }

    /**
     * Drawn twice at right angles so the flat sprite shows from every side, blade down. When animated the weapon is
     * dropped from above and slams into the chest.
     */
    private void spawnWeapon(World world, Location ground, float yaw, ItemStack weapon, Body body, boolean animated) {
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
                entity.setTransformation(weaponTransform(animated ? 1.6F : 0.18F));
                entity.addScoreboardTag(TAG);
            });
            body.parts.add(display);
            body.weapons.add(display);
        }
        if (!animated) {
            return;
        }
        later(body, 3, () -> {
            for (ItemDisplay display : body.weapons) {
                display.setInterpolationDelay(0);
                display.setInterpolationDuration(5);
                display.setTransformation(weaponTransform(0.18F));
            }
        });
        later(body, 8, () -> { // impact
            Location hit = ground.clone().add(0, 0.7, 0);
            world.playSound(hit, Sound.ITEM_TRIDENT_HIT_GROUND, 1.0F, 0.9F);
            world.spawnParticle(Particle.CRIT, hit, 12, 0.15, 0.1, 0.15, 0.2);
            world.spawnParticle(Particle.DUST, hit, 14, 0.2, 0.1, 0.2, new Particle.DustOptions(Color.fromRGB(150, 12, 12), 1.3F));
        });
    }

    private void spawnEggOrbit(World world, Location ground, Body body) {
        if (!body.alive) {
            return;
        }
        body.egg = world.spawn(ground.clone().add(0, 1.55, 0), ItemDisplay.class, entity -> {
            entity.setItemStack(new ItemStack(Material.DRAGON_EGG));
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setPersistent(false);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setViewRange(0.6F);
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setTransformation(eggTransform(0.0F));
            entity.addScoreboardTag(TAG);
        });
        body.parts.add(body.egg);
        body.nextSpinAt = System.currentTimeMillis();
        world.playSound(ground, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7F, 0.6F);
    }

    // ---- transformations -------------------------------------------------------------------------------------------

    private static Transformation labelTransform(float scale) {
        return new Transformation(new Vector3f(0, 0, 0), new Quaternionf(), new Vector3f(scale, scale, scale), new Quaternionf());
    }

    private static Transformation weaponTransform(float height) {
        return new Transformation(
                new Vector3f(0.0F, height, 0.0F),
                new Quaternionf(new AxisAngle4f(WEAPON_ANGLE, 0, 0, 1)),
                new Vector3f(1.25F, 1.25F, 1.25F),
                new Quaternionf());
    }

    private static Transformation eggTransform(float angle) {
        return new Transformation(
                new Vector3f(0, 0, 0),
                new Quaternionf(new AxisAngle4f(angle, 0, 1, 0)),
                new Vector3f(0.55F, 0.55F, 0.55F),
                new Quaternionf());
    }

    /** Whether an End War match is running; asks the main plugin by reflection and assumes yes if it cannot. */
    private boolean matchRunning() {
        try {
            Object service = plugin.getClass().getMethod("getEndWarService").invoke(plugin);
            Object result = service.getClass().getMethod("isGameRunning").invoke(service);
            return !(result instanceof Boolean running) || running;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            return true;
        }
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------

    /** Runs later unless the body has been removed in the meantime. */
    private void later(Body body, int ticks, Runnable action) {
        Runnable guarded = () -> {
            if (body.alive) {
                action.run();
            }
        };
        if (ticks <= 0) {
            guarded.run();
        } else {
            plugin.getServer().getScheduler().runTaskLater(plugin, guarded, ticks);
        }
    }

    private void destroy(Body body, boolean poof) {
        World world = body.where == null ? null : body.where.getWorld();
        if (poof && world != null) {
            world.spawnParticle(Particle.CLOUD, body.where.clone().add(0, 0.4, 0), 12, 0.35, 0.2, 0.35, 0.01);
            world.spawnParticle(Particle.SOUL, body.where.clone().add(0, 0.6, 0), 14, 0.3, 0.3, 0.3, 0.05);
        }
        for (Entity entity : body.parts) {
            if (entity != null) {
                entity.remove();
            }
        }
        body.parts.clear();
        body.weapons.clear();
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
