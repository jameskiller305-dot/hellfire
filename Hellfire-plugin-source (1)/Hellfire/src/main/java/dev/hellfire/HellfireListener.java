package dev.hellfire;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class HellfireListener implements Listener {

    private final JavaPlugin plugin;
    private final HellfireItem item;
    private final HellboundPayload payload;
    private final Map<UUID, Long> cooldowns = new HashMap<>();

    public HellfireListener(JavaPlugin plugin, HellfireItem item, HellboundPayload payload) {
        this.plugin = plugin;
        this.item = item;
        this.payload = payload;
    }

    // ---- Passive #1: Flame I -------------------------------------------------

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (!item.isHellfire(event.getBow())) return;
        if (event.getProjectile() instanceof AbstractArrow arrow) {
            arrow.setFireTicks(flameTicks());
            arrow.getPersistentDataContainer().set(item.key(), PersistentDataType.BYTE, (byte) 1);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onArrowHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof AbstractArrow arrow)) return;
        if (!arrow.getPersistentDataContainer().has(item.key(), PersistentDataType.BYTE)) return;
        if (!(event.getHitEntity() instanceof LivingEntity victim)) return;
        // Run next tick so our duration overrides vanilla's burning-arrow ignition.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (victim.isValid() && !victim.isDead()) victim.setFireTicks(flameTicks());
        });
    }

    private int flameTicks() {
        return plugin.getConfig().getInt("passives.flame-seconds", 5) * 20;
    }

    // ---- Passive #3: Explosive Immunity -------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        DamageCause cause = event.getCause();
        if (cause != DamageCause.BLOCK_EXPLOSION && cause != DamageCause.ENTITY_EXPLOSION) return;
        if (payload.isImmune(player) || item.isHolding(player)) {
            event.setCancelled(true);
        }
    }

    // ---- Ability: Hellbound Payload ------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        if (!item.isHellfire(player.getInventory().getItemInMainHand())) return;

        // Let players still use chests, doors, buttons, etc.
        if (action == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null
                && event.getClickedBlock().getType().isInteractable() && !player.isSneaking()) {
            return;
        }
        if (plugin.getConfig().getBoolean("ability.require-sneak", false) && !player.isSneaking()) return;

        long now = System.currentTimeMillis();
        long readyAt = cooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < readyAt) {
            long seconds = (readyAt - now + 999) / 1000;
            player.sendActionBar(Component.text("Hellbound Payload ready in " + seconds + "s", NamedTextColor.GOLD));
            return; // on cooldown: normal crossbow behaviour
        }

        event.setCancelled(true); // don't also charge or fire an arrow
        long cooldownMs = (long) (plugin.getConfig().getDouble("ability.cooldown-seconds", 20) * 1000);
        cooldowns.put(player.getUniqueId(), now + cooldownMs);
        payload.launch(player);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cooldowns.remove(event.getPlayer().getUniqueId());
    }
}
