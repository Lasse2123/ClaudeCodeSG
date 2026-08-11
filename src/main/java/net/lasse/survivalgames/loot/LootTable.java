package net.lasse.survivalgames.loot;

import net.lasse.survivalgames.util.ItemBuilder;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.logging.Logger;

public class LootTable {

    private final List<LootItem> commonItems;
    private final List<LootItem> rareItems;
    private final double commonChance;
    private final int minRollsPerChest;
    private final int maxRollsPerChest;

    public LootTable(List<LootItem> commonItems, List<LootItem> rareItems,
                     double commonChance, int minRollsPerChest, int maxRollsPerChest) {
        this.commonItems = commonItems;
        this.rareItems = rareItems;
        this.commonChance = commonChance;
        this.minRollsPerChest = minRollsPerChest;
        this.maxRollsPerChest = maxRollsPerChest;
    }

    public static LootTable loadFromConfig(FileConfiguration config, Logger logger) {
        ConfigurationSection lootSection = config.getConfigurationSection("loot");
        if (lootSection == null) {
            logger.severe("Missing 'loot' section in config.yml.");
            return new LootTable(new ArrayList<>(), new ArrayList<>(), 0.7, 3, 6);
        }

        double commonChance = lootSection.getDouble("common-chance", 0.7);
        int minRolls = lootSection.getInt("rolls-per-chest.min", 3);
        int maxRolls = lootSection.getInt("rolls-per-chest.max", 6);

        List<LootItem> commonItems = loadItemList(lootSection.getMapList("common-items"), logger);
        List<LootItem> rareItems = loadItemList(lootSection.getMapList("rare-items"), logger);

        return new LootTable(commonItems, rareItems, commonChance, minRolls, maxRolls);
    }

    private static List<LootItem> loadItemList(List<Map<?, ?>> rawList, Logger logger) {
        List<LootItem> result = new ArrayList<>();
        for (Map<?, ?> raw : rawList) {
            ItemStack template = ItemBuilder.fromMap(raw, logger);
            if (template == null) continue;

            int min = 1, max = 1;
            Object amountObj = raw.get("amount");
            if (amountObj instanceof Map<?, ?> amountMap) {
                min = ItemBuilder.intOrDefault(amountMap.get("min"), 1);
                max = ItemBuilder.intOrDefault(amountMap.get("max"), min);
            }
            result.add(new LootItem(template, min, max));
        }
        return result;
    }

    // Each chest independently rolls N items (N in [minRollsPerChest, maxRollsPerChest]);
    // each roll independently picks the common or rare pool by commonChance, then a random
    // item from that pool. This is intentionally simple (no duplicate-prevention, no
    // guaranteed-rare-per-chest) to match a classic SG "open several chests to gear up" feel.
    public List<ItemStack> rollChestContents(Random random) {
        List<ItemStack> result = new ArrayList<>();
        if (commonItems.isEmpty() && rareItems.isEmpty()) return result;

        int span = Math.max(1, maxRollsPerChest - minRollsPerChest + 1);
        int rolls = minRollsPerChest == maxRollsPerChest ? minRollsPerChest : minRollsPerChest + random.nextInt(span);

        for (int i = 0; i < rolls; i++) {
            boolean useCommon = random.nextDouble() < commonChance;
            List<LootItem> pool = useCommon && !commonItems.isEmpty() ? commonItems
                    : !rareItems.isEmpty() ? rareItems : commonItems;
            if (pool.isEmpty()) continue;
            LootItem picked = pool.get(random.nextInt(pool.size()));
            result.add(picked.roll(random));
        }
        return result;
    }
}
