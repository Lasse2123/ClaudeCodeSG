package net.lasse.survivalgames.loot;

import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class ChestRefillService {

    private final Random random = new Random();
    private LootTable lootTable;

    public ChestRefillService(LootTable lootTable) {
        this.lootTable = lootTable;
    }

    public void setLootTable(LootTable lootTable) {
        this.lootTable = lootTable;
    }

    public int refillChestsInRegion(World world, Location center, double radius) {
        int count = 0;
        for (BlockState state : findChestsInRegion(world, center, radius)) {
            Chest chest = (Chest) state;
            chest.getBlockInventory().clear();
            for (ItemStack item : lootTable.rollChestContents(random)) {
                chest.getBlockInventory().addItem(item);
            }
            count++;
        }
        return count;
    }

    public void clearChestsInRegion(World world, Location center, double radius) {
        for (BlockState state : findChestsInRegion(world, center, radius)) {
            ((Chest) state).getBlockInventory().clear();
        }
    }

    // Scans by chunk (not by raw block coordinate) and reads each chunk's tile-entity list,
    // since walking every block in a 300x300 cuboid across full world height would be far
    // more expensive than the handful of chunk lookups this needs. Chests are expected to
    // already be placed by the map builder; this never creates or destroys chest blocks.
    //
    // Chunks that are not currently loaded are skipped rather than force-loaded. A default
    // 300-wide arena is a 19x19 = 361-chunk region, and this runs at the GRACE transition —
    // the exact moment players have just teleported in and the chunk cache is coldest, so
    // generating/loading all of them synchronously would stall the main thread hard. The
    // trade-off: a chest in a chunk nobody has loaded yet may not be refilled until a player
    // walks over and loads it naturally. Acceptable here, since a chest nobody can reach is a
    // chest nobody is looting, and the arena spawn ring keeps the playable core loaded.
    private List<BlockState> findChestsInRegion(World world, Location center, double radius) {
        List<BlockState> chests = new ArrayList<>();
        int minChunkX = (int) Math.floor(center.getX() - radius) >> 4;
        int maxChunkX = (int) Math.floor(center.getX() + radius) >> 4;
        int minChunkZ = (int) Math.floor(center.getZ() - radius) >> 4;
        int maxChunkZ = (int) Math.floor(center.getZ() + radius) >> 4;

        double minX = center.getX() - radius, maxX = center.getX() + radius;
        double minZ = center.getZ() - radius, maxZ = center.getZ() + radius;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!world.isChunkLoaded(cx, cz)) continue;
                Chunk chunk = world.getChunkAt(cx, cz);
                for (BlockState state : chunk.getTileEntities()) {
                    if (state instanceof Chest) {
                        double x = state.getX(), z = state.getZ();
                        if (x >= minX && x <= maxX && z >= minZ && z <= maxZ) {
                            chests.add(state);
                        }
                    }
                }
            }
        }
        return chests;
    }
}
