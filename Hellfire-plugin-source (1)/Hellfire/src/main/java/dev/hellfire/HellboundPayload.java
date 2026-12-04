package dev.hellfire;

import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.vehicle.VehicleEntityCollisionEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Hellbound Payload: a flaming TNT minecart that flies straight and detonates on impact. */
public final class HellboundPayload implements Listener {

    private final JavaPlugin plugin;
    private final org.bukkit.NamespacedKey cartKey;
    private final Set<UUID> immune = new HashSet<>();
    private final Set<ExplosiveMinecart> active = new HashSet<>();

    public HellboundPayload(JavaPlugin plugin, HellfireItem item) {
        this.plugin = plugin;
        this.cartKey = new org.bukkit.NamespacedKey(plugin, "hellbound_cart");
    }

    /** True while one of our explosions is going off and this player is its owner. */
    public boolean isImmune(Player player) {
        return immune.contains(player.getUniqueId());
    }

    public void shutdown() {
        for (ExplosiveMinecart cart : Set.copyOf(active)) cart.remove();
        active.clear();
    }

    public void launch(Player owner) {
        FileConfiguration cfg = plugin.getConfig();
        double speed = Math.max(0.3, cfg.getDouble("ability.projectile-speed", 1.8));
        double maxRange = cfg.getDouble("ability.max-range", 80);

        World world = owner.getWorld();
        Location eye = owner.getEyeLocation();
        Vector dir = eye.getDirection().normalize();

        Location spawnAt = eye.clone().add(dir.clone().multiply(0.8)).subtract(0, 0.35, 0);
        ExplosiveMinecart cart = world.spawn(spawnAt, ExplosiveMinecart.class, c -> {
            c.setGravity(false);
            c.setInvulnerable(true);
            c.setSilent(true);
            c.setPersistent(false);
            c.setVisualFire(true);
            c.setVelocity(new Vector());
            c.getPersistentDataContainer().set(cartKey, PersistentDataType.BYTE, (byte) 1);
        });
        active.add(cart);

        world.playSound(eye, Sound.ITEM_FIRECHARGE_USE, SoundCategory.PLAYERS, 2f, 0.6f);
        world.playSound(eye, Sound.ENTITY_BLAZE_SHOOT, SoundCategory.PLAYERS, 1.5f, 0.5f);

        new BukkitRunnable() {
            final Location pos = eye.clone();
            double travelled = 0;

            @Override
            public void run() {
                if (!cart.isValid()) {
                    active.remove(cart);
                    cancel();
                    return;
                }
                if (!world.isChunkLoaded(pos.getBlockX() >> 4, pos.getBlockZ() >> 4)) {
                    finish();
                    return;
                }

                Location from = pos.clone();
                RayTraceResult hit = world.rayTrace(from, dir, speed, FluidCollisionMode.NEVER, true, 0.5,
                        entity -> isTarget(entity, owner));

                if (hit != null) {
                    Location impact = hit.getHitPosition().toLocation(world);
                    BlockFace face = hit.getHitBlockFace();
                    if (face != null) impact.add(face.getDirection().multiply(0.25));
                    finish();
                    detonate(owner, impact);
                    return;
                }

                pos.add(dir.clone().multiply(speed));
                travelled += speed;
                spawnTrail(world, from, dir, speed);

                Location cartLoc = pos.clone().subtract(0, 0.35, 0);
                cartLoc.setDirection(dir);
                cart.teleport(cartLoc);

                if (travelled >= maxRange) {
                    finish();
                    detonate(owner, pos.clone());
                }
            }

            private void finish() {
                cart.remove();
                active.remove(cart);
                cancel();
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private static boolean isTarget(Entity entity, Player owner) {
        if (!(entity instanceof LivingEntity)) return false;
        if (entity.getUniqueId().equals(owner.getUniqueId())) return false;
        if (entity instanceof ArmorStand) return false;
        if (entity instanceof Player p && p.getGameMode() == GameMode.SPECTATOR) return false;
        return !entity.isDead();
    }

    private void spawnTrail(World world, Location from, Vector dir, double speed) {
        Particle.DustOptions orange = new Particle.DustOptions(Color.fromRGB(255, 140, 0), 1.6f);
        Particle.DustOptions red = new Particle.DustOptions(Color.fromRGB(220, 30, 0), 1.4f);
        for (int i = 0; i < 4; i++) {
            Location p = from.clone().add(dir.clone().multiply(speed * i / 4.0));
            world.spawnParticle(Particle.FLAME, p, 4, 0.25, 0.25, 0.25, 0.02);
            world.spawnParticle(Particle.DUST, p, 3, 0.3, 0.3, 0.3, 0, orange);
            world.spawnParticle(Particle.DUST, p, 2, 0.3, 0.3, 0.3, 0, red);
            world.spawnParticle(Particle.LARGE_SMOKE, p, 2, 0.15, 0.15, 0.15, 0.01);
            world.spawnParticle(Particle.SMOKE, p, 3, 0.2, 0.2, 0.2, 0.01);
        }
    }

    private void detonate(Player owner, Location loc) {
        FileConfiguration cfg = plugin.getConfig();
        World world = loc.getWorld();
        float power = (float) cfg.getDouble("ability.explosion-power", 4.0);
        boolean breakBlocks = cfg.getBoolean("ability.explosion-break-blocks", false);
        boolean fireBlocks = cfg.getBoolean("ability.explosion-set-fire-to-blocks", false);
        int igniteTicks = (int) (cfg.getDouble("ability.ignite-seconds", 4) * 20);
        double knockback = cfg.getDouble("ability.knockback-strength", 1.6);
        double radius = power * 2.0;

        // The wielder is immune to this blast, even at point-blank range.
        immune.add(owner.getUniqueId());
        try {
            world.createExplosion(loc, power, fireBlocks, breakBlocks, owner);
        } finally {
            immune.remove(owner.getUniqueId());
        }

        for (LivingEntity target : world.getNearbyLivingEntities(loc, radius)) {
            if (target.getUniqueId().equals(owner.getUniqueId())) continue;
            if (target instanceof ArmorStand) continue;
            if (target instanceof Player p
                    && (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR)) continue;

            target.setFireTicks(Math.max(target.getFireTicks(), igniteTicks));

            Vector away = target.getLocation().toVector().subtract(loc.toVector());
            double dist = away.length();
            if (dist < 0.001) away = new Vector(0, 1, 0); else away.normalize();
            double falloff = 1.0 - Math.min(1.0, dist / radius);
            away.multiply(knockback * falloff);
            away.setY(away.getY() + 0.4 * falloff);
            target.setVelocity(target.getVelocity().add(away));
        }

        // Visuals and sound
        world.spawnParticle(Particle.EXPLOSION_EMITTER, loc, 2);
        world.spawnParticle(Particle.FLAME, loc, 200, radius / 3, radius / 3, radius / 3, 0.2);
        world.spawnParticle(Particle.LAVA, loc, 50, radius / 3, radius / 3, radius / 3, 0);
        world.spawnParticle(Particle.LARGE_SMOKE, loc, 80, radius / 3, radius / 3, radius / 3, 0.1);
        world.playSound(loc, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.BLOCKS, 5f, 0.5f);
        world.playSound(loc, Sound.ENTITY_DRAGON_FIREBALL_EXPLODE, SoundCategory.BLOCKS, 3f, 0.6f);
    }

    // ---- Keep the projectile from detonating itself or being hijacked ------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onCartCollision(VehicleEntityCollisionEvent event) {
        if (isOurCart(event.getVehicle())) {
            event.setCancelled(true);
            event.setCollisionCancelled(true);
            event.setPickupCancelled(true);
        }
    }

    /** Burning arrows would prime a TNT minecart, so let them pass through ours. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onArrowHitCart(ProjectileHitEvent event) {
        if (event.getHitEntity() != null && isOurCart(event.getHitEntity())) {
            event.setCancelled(true);
        }
    }

    private boolean isOurCart(Entity entity) {
        return entity instanceof ExplosiveMinecart
                && entity.getPersistentDataContainer().has(cartKey, PersistentDataType.BYTE);
    }
}
