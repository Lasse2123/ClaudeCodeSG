package net.lasse.survivalgames.listeners;

import net.lasse.survivalgames.game.GameManager;
import net.lasse.survivalgames.scoreboard.ScoreboardManager;
import net.lasse.survivalgames.stats.StatsManager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public class PlayerJoinQuitListener implements Listener {

    private final GameManager gameManager;
    private final StatsManager statsManager;
    private final ScoreboardManager scoreboardManager;

    public PlayerJoinQuitListener(GameManager gameManager, StatsManager statsManager, ScoreboardManager scoreboardManager) {
        this.gameManager = gameManager;
        this.statsManager = statsManager;
        this.scoreboardManager = scoreboardManager;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        statsManager.updateName(event.getPlayer().getUniqueId(), event.getPlayer().getName());
        scoreboardManager.updateFor(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // Treated as a death-equivalent removal from the alive count, but with no kill
        // credited to anyone — disconnecting isn't the same as being beaten.
        gameManager.handleDisconnect(event.getPlayer().getUniqueId());
    }
}
