package net.lasse.survivalgames.listeners;

import net.lasse.survivalgames.game.GameManager;
import org.bukkit.GameMode;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.UUID;

public class PlayerRespawnListener implements Listener {

    private final GameManager gameManager;

    public PlayerRespawnListener(GameManager gameManager) {
        this.gameManager = gameManager;
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        if (!gameManager.isArenaValid()) return;
        UUID uuid = event.getPlayer().getUniqueId();

        if (gameManager.isEliminated(uuid)) {
            // Keep eliminated players spectating the arena (not the lobby) so they can
            // watch the rest of the match; RESETTING is what sends everyone to the lobby.
            event.setRespawnLocation(gameManager.getArena().getBorderCenter().clone().add(0, 10, 0));
            event.getPlayer().setGameMode(GameMode.SPECTATOR);
        } else {
            event.setRespawnLocation(gameManager.getArena().getLobbyLocation());
        }
    }
}
