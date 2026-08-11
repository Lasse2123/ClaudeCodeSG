package net.lasse.survivalgames.listeners;

import net.lasse.survivalgames.game.GameManager;
import net.lasse.survivalgames.scoreboard.ScoreboardManager;
import net.lasse.survivalgames.stats.StatsManager;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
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
        Player player = event.getPlayer();
        statsManager.updateName(player.getUniqueId(), player.getName());
        reconcileJoinState(player);
        scoreboardManager.updateFor(player);
    }

    /**
     * Puts a reconnecting player back into a state consistent with the match.
     *
     * Quitting mid-match eliminates the player (see onQuit), but Minecraft logs them back in
     * exactly where they logged out — inside the arena, in survival, still holding their kit
     * and loot. That made a reconnected quitter a free, killable gear pinata that credits
     * nobody (handleDeath returns early for an already-eliminated victim), so an eliminated
     * player is forced into spectator at the same spectate point PlayerRespawnListener uses.
     *
     * A player who was never in the match at all but logs in inside the arena world during a
     * live match is bounced to the lobby so nobody wanders into a running game. Anyone logging
     * in outside the arena world is left completely alone — the lobby is itself in the arena
     * world, so teleporting them there would drag unrelated players across worlds.
     */
    private void reconcileJoinState(Player player) {
        if (!gameManager.isArenaValid()) return;

        if (gameManager.isEliminated(player.getUniqueId())) {
            player.setGameMode(GameMode.SPECTATOR);
            player.teleport(gameManager.getArena().getBorderCenter().clone().add(0, 10, 0));
            return;
        }

        if (!gameManager.isInvolved(player.getUniqueId())
                && gameManager.isMatchInProgress()
                && gameManager.isInArena(player)) {
            player.teleport(gameManager.getArena().getLobbyLocation());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // Treated as a death-equivalent removal from the alive count, but with no kill
        // credited to anyone — disconnecting isn't the same as being beaten.
        gameManager.handleDisconnect(event.getPlayer().getUniqueId());
    }
}
