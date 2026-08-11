package net.lasse.survivalgames.listeners;

import net.lasse.survivalgames.game.GameManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;

public class BlockProtectionListener implements Listener {

    private final GameManager gameManager;

    public BlockProtectionListener(GameManager gameManager) {
        this.gameManager = gameManager;
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (!isAllowed(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!isAllowed(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /**
     * Block protection is deliberately narrow: it only ever applies to a non-admin standing
     * inside the arena world while a match is actually in progress. Outside the arena world,
     * outside a match, or for anyone with `survivalgames.admin`, building is untouched — the
     * documented setup workflow (build the map, walk it running /sg setspawn) needs that, and
     * a Survival Games plugin has no business freezing blocks in a server's other worlds.
     */
    private boolean isAllowed(Player player) {
        if (player.hasPermission("survivalgames.admin")) return true;
        if (!gameManager.isInArena(player)) return true;
        if (!gameManager.isMatchInProgress()) return true;
        return gameManager.isAlive(player.getUniqueId());
    }
}
