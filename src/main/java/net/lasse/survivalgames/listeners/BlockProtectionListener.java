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

    private boolean isAllowed(Player player) {
        return gameManager.isMatchInProgress() && gameManager.isAlive(player.getUniqueId());
    }
}
