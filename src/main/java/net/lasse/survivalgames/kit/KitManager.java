package net.lasse.survivalgames.kit;

import net.lasse.survivalgames.util.ItemBuilder;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

public class KitManager {

    private final Logger logger;
    private final Map<String, Kit> kits = new LinkedHashMap<>();
    private final Map<UUID, String> selections = new HashMap<>();
    private String defaultKitId;

    public KitManager(Logger logger) {
        this.logger = logger;
    }

    public void load(FileConfiguration config) {
        kits.clear();
        defaultKitId = config.getString("default-kit", "fighter");

        ConfigurationSection kitsSection = config.getConfigurationSection("kits");
        if (kitsSection == null) {
            logger.severe("Missing 'kits' section in config.yml.");
            return;
        }

        for (String kitId : kitsSection.getKeys(false)) {
            ConfigurationSection kitSection = kitsSection.getConfigurationSection(kitId);
            if (kitSection == null) continue;

            String displayName = kitSection.getString("display-name", kitId);

            List<ItemStack> items = new ArrayList<>();
            for (Map<?, ?> raw : kitSection.getMapList("items")) {
                ItemStack item = ItemBuilder.fromMap(raw, logger);
                if (item == null) continue;
                item.setAmount(ItemBuilder.intOrDefault(raw.get("amount"), 1));
                items.add(item);
            }

            List<PotionEffect> effects = new ArrayList<>();
            for (Map<?, ?> raw : kitSection.getMapList("effects")) {
                Object typeObj = raw.get("type");
                if (typeObj == null) continue;
                PotionEffectType type = Registry.POTION_EFFECT_TYPE.get(NamespacedKey.minecraft(String.valueOf(typeObj).toLowerCase()));
                if (type == null) {
                    logger.warning("Unknown potion effect type '" + typeObj + "' in kit '" + kitId + "'.");
                    continue;
                }
                int durationSeconds = ItemBuilder.intOrDefault(raw.get("duration-seconds"), 30);
                int amplifier = ItemBuilder.intOrDefault(raw.get("amplifier"), 0);
                effects.add(new PotionEffect(type, durationSeconds * 20, amplifier));
            }

            kits.put(kitId, new Kit(kitId, displayName, items, effects));
        }

        if (!kits.containsKey(defaultKitId) && !kits.isEmpty()) {
            defaultKitId = kits.keySet().iterator().next();
        }
    }

    public Kit getKit(String id) {
        return kits.get(id);
    }

    public Kit getDefaultKit() {
        return kits.get(defaultKitId);
    }

    public Collection<Kit> getKits() {
        return kits.values();
    }

    public boolean setPlayerKit(UUID uuid, String kitId) {
        if (!kits.containsKey(kitId)) return false;
        selections.put(uuid, kitId);
        return true;
    }

    public Kit getSelectedKit(UUID uuid) {
        String id = selections.get(uuid);
        return id != null && kits.containsKey(id) ? kits.get(id) : getDefaultKit();
    }

    public void clearSelections() {
        selections.clear();
    }
}
