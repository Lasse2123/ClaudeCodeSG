package net.lasse.survivalgames.loot;

import org.bukkit.inventory.ItemStack;

import java.util.Random;

public class LootItem {

    private final ItemStack template;
    private final int minAmount;
    private final int maxAmount;

    public LootItem(ItemStack template, int minAmount, int maxAmount) {
        this.template = template;
        this.minAmount = minAmount;
        this.maxAmount = maxAmount;
    }

    public ItemStack roll(Random random) {
        ItemStack result = template.clone();
        int span = Math.max(1, maxAmount - minAmount + 1);
        int amount = minAmount == maxAmount ? minAmount : minAmount + random.nextInt(span);
        result.setAmount(Math.max(1, amount));
        return result;
    }
}
