package net.lasse.survivalgames.scoreboard;

import net.lasse.survivalgames.game.GameManager;
import net.lasse.survivalgames.game.GamePhase;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Owns the sidebar for Survival Games participants only.
 *
 * Two rules keep this from stepping on the rest of the server:
 * 1. Only players the GameManager is actually tracking (lobby, alive, or eliminated) ever get
 *    a scoreboard set on them. Everyone else is skipped entirely, so a player who never ran
 *    /sg join keeps whatever scoreboard another plugin gave them.
 * 2. Each participant's Scoreboard/Objective is allocated once and cached, then its scores are
 *    updated in place. Reallocating and re-calling setScoreboard() every second would wipe any
 *    other plugin's teams/nametag colours once per second even for players who do use SG.
 */
public class ScoreboardManager {

    private static final String OBJECTIVE_NAME = "sg";

    private final Plugin plugin;
    private final GameManager gameManager;
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private BukkitTask task;

    public ScoreboardManager(Plugin plugin, GameManager gameManager) {
        this.plugin = plugin;
        this.gameManager = gameManager;
    }

    public void start() {
        if (task != null) return;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::updateAll, 20L, 20L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    public void updateAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            updateFor(player);
        }
        purgeStaleBoards();
    }

    public void updateFor(Player player) {
        if (!gameManager.isInvolved(player.getUniqueId())) {
            // Not an SG player (any more). If we ever gave them a board, hand it back.
            if (boards.containsKey(player.getUniqueId())) {
                removeFor(player);
            }
            return;
        }

        Scoreboard board = boards.get(player.getUniqueId());
        if (board == null) {
            board = Bukkit.getScoreboardManager().getNewScoreboard();
            Objective objective = board.registerNewObjective(OBJECTIVE_NAME, "dummy", "§6§lSurvival Games");
            objective.setDisplaySlot(DisplaySlot.SIDEBAR);
            boards.put(player.getUniqueId(), board);
            player.setScoreboard(board);
        }

        Objective objective = board.getObjective(OBJECTIVE_NAME);
        if (objective == null) return;

        // Sidebar entries are keyed by their own text, so a changed line means a new entry:
        // reset the entries that are no longer displayed rather than letting them pile up.
        List<String> lines = buildLines(player);
        // Snapshot the entry set before resetting any of it — resetScores() mutates the board's
        // own entry collection, so iterating it directly would risk a concurrent modification.
        for (String existing : new ArrayList<>(board.getEntries())) {
            if (!lines.contains(existing)) {
                board.resetScores(existing);
            }
        }
        int score = lines.size();
        for (String line : lines) {
            objective.getScore(line).setScore(score--);
        }
    }

    public void removeFor(Player player) {
        boards.remove(player.getUniqueId());
        player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
    }

    // Drops cached boards for players who went offline, so the map doesn't grow forever.
    private void purgeStaleBoards() {
        Iterator<UUID> it = boards.keySet().iterator();
        while (it.hasNext()) {
            if (Bukkit.getPlayer(it.next()) == null) {
                it.remove();
            }
        }
    }

    private List<String> buildLines(Player player) {
        GamePhase phase = gameManager.getPhase();
        return List.of(
                "§7Phase: §f" + phase.name(),
                "§7Alive: §f" + gameManager.getAlivePlayers().size(),
                "§7" + timeLabel(phase) + ": §f" + gameManager.getSecondsRemainingInPhase() + "s",
                "§7Your kills: §f" + gameManager.getKillsThisMatch(player.getUniqueId())
        );
    }

    // The seconds figure means something different per phase (see
    // GameManager#getSecondsRemainingInPhase), so the label has to say which deadline it is.
    private String timeLabel(GamePhase phase) {
        return switch (phase) {
            case ACTIVE -> "Border in";
            case BORDER_SHRINK -> "Shrink ends";
            case DEATHMATCH -> "Sudden death";
            default -> "Time";
        };
    }
}
