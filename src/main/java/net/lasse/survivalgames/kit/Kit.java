package net.lasse.survivalgames.kit;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;

import java.util.List;

public class Kit {

    private final String id;
    private final String displayName;
    private final List<ItemStack> items;
    private final List<PotionEffect> effects;

    public Kit(String id, String displayName, List<ItemStack> items, List<PotionEffect> effects) {
        this.id = id;
        this.displayName = displayName;
        this.items = items;
        this.effects = effects;
    }

    public String getId() { return id; }
    public String getDisplayName() { return displayName; }

    public void apply(Player player) {
        PlayerInventory inv = player.getInventory();
        inv.clear();
        inv.setHelmet(null);
        inv.setChestplate(null);
        inv.setLeggings(null);
        inv.setBoots(null);

        // Armor pieces are identified by material-name suffix rather than a config flag,
        // since Bukkit's Material enum names are consistent (e.g. IRON_HELMET) and this
        // keeps the config format simple (just a flat items list per kit).
        for (ItemStack item : items) {
            ItemStack clone = item.clone();
            String name = clone.getType().name();
            if (name.endsWith("_HELMET")) {
                inv.setHelmet(clone);
            } else if (name.endsWith("_CHESTPLATE")) {
                inv.setChestplate(clone);
            } else if (name.endsWith("_LEGGINGS")) {
                inv.setLeggings(clone);
            } else if (name.endsWith("_BOOTS")) {
                inv.setBoots(clone);
            } else {
                inv.addItem(clone);
            }
        }

        for (PotionEffect effect : effects) {
            player.addPotionEffect(effect);
        }
    }
}
