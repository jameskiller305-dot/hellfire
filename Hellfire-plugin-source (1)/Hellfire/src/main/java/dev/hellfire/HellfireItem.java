package dev.hellfire;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

public final class HellfireItem {

    private final NamespacedKey key;

    public HellfireItem(JavaPlugin plugin) {
        this.key = new NamespacedKey(plugin, "hellfire");
    }

    public NamespacedKey key() {
        return key;
    }

    public ItemStack create() {
        ItemStack stack = new ItemStack(Material.CROSSBOW);
        stack.editMeta(meta -> {
            meta.displayName(line("Hellfire", NamedTextColor.RED).decorate(TextDecoration.BOLD));
            meta.lore(List.of(
                    Component.text("\"One shot is all it takes to turn everything to ash.\"", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, true),
                    Component.empty(),
                    line("Passive: Flame I", NamedTextColor.GOLD),
                    line("Passive: Quick Charge IV", NamedTextColor.GOLD),
                    line("Passive: Explosive Immunity", NamedTextColor.GOLD),
                    Component.empty(),
                    line("Ability: Hellbound Payload", TextColor.color(0xFF5500)),
                    line("Right-click to launch a flaming TNT minecart.", NamedTextColor.DARK_GRAY)
            ));
            meta.setUnbreakable(true);
            // Quick Charge normally caps at III, so this is an unsafe enchant.
            meta.addEnchant(Enchantment.QUICK_CHARGE, 4, true);
            meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        });
        return stack;
    }

    public boolean isHellfire(ItemStack stack) {
        if (stack == null || stack.getType() != Material.CROSSBOW || !stack.hasItemMeta()) return false;
        return stack.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    /** True if the player holds Hellfire in either hand. */
    public boolean isHolding(Player player) {
        return isHellfire(player.getInventory().getItemInMainHand())
                || isHellfire(player.getInventory().getItemInOffHand());
    }

    private static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }
}
