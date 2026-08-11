package net.lasse.survivalgames.util;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.Map;
import java.util.logging.Logger;

public class ItemBuilder {

    private final ItemStack item;

    public ItemBuilder(Material material) {
        this.item = new ItemStack(material);
    }

    public ItemBuilder name(String name) {
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(name);
        item.setItemMeta(meta);
        return this;
    }

    public ItemBuilder enchant(Enchantment enchantment, int level) {
        item.addUnsafeEnchantment(enchantment, level);
        return this;
    }

    public ItemBuilder basePotionType(PotionType potionType) {
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof PotionMeta potionMeta) {
            potionMeta.setBasePotionType(potionType);
            item.setItemMeta(potionMeta);
        }
        return this;
    }

    public ItemStack build() {
        return item;
    }

    public static int intOrDefault(Object value, int def) {
        return value instanceof Number ? ((Number) value).intValue() : def;
    }

    /**
     * Builds an item's identity (material/name/enchants/potion type) from a raw YAML map.
     * Amount is always left at 1 here; callers own amount semantics (kits use a flat count,
     * loot uses a min/max roll range), so this method deliberately ignores "amount".
     */
    public static ItemStack fromMap(Map<?, ?> data, Logger logger) {
        Object materialObj = data.get("material");
        if (materialObj == null) {
            logger.warning("Item config entry missing 'material', skipping.");
            return null;
        }
        Material material;
        try {
            material = Material.valueOf(String.valueOf(materialObj).toUpperCase());
        } catch (IllegalArgumentException e) {
            logger.warning("Unknown material '" + materialObj + "', skipping.");
            return null;
        }

        ItemBuilder builder = new ItemBuilder(material);

        Object nameObj = data.get("name");
        if (nameObj != null) {
            builder.name(String.valueOf(nameObj));
        }

        Object enchantObj = data.get("enchant");
        if (enchantObj instanceof Map<?, ?> enchantMap) {
            for (Map.Entry<?, ?> entry : enchantMap.entrySet()) {
                String key = String.valueOf(entry.getKey()).toLowerCase();
                Enchantment enchantment = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(key));
                if (enchantment == null) {
                    logger.warning("Unknown enchantment '" + key + "', skipping.");
                    continue;
                }
                builder.enchant(enchantment, intOrDefault(entry.getValue(), 1));
            }
        }

        Object potionObj = data.get("potion-effect");
        if (potionObj != null) {
            String potionKey = String.valueOf(potionObj).toLowerCase();
            PotionType potionType = Registry.POTION.get(NamespacedKey.minecraft(potionKey));
            if (potionType == null) {
                logger.warning("Unknown potion type '" + potionKey + "', skipping.");
            } else {
                builder.basePotionType(potionType);
            }
        }

        return builder.build();
    }
}
