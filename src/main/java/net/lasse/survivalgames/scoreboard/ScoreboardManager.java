package net.lasse.survivalgames.scoreboard;

import net.lasse.survivalgames.game.GameManager;
import net.lasse.survivalgames.game.GamePhase;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;

import java.util.List;

public class ScoreboardManager {

    private final Plugin plugin;
    private final GameManager gameManager;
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
    }

    public void updateFor(Player player) {
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective objective = board.registerNewObjective("sg", "dummy", "§6§lSurvival Games");
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);

        List<String> lines = buildLines(player);
        int score = lines.size();
        for (String line : lines) {
            Score s = objective.getScore(line);
            s.setScore(score--);
        }

        player.setScoreboard(board);
    }

    public void removeFor(Player player) {
        player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
    }

    private List<String> buildLines(Player player) {
        GamePhase phase = gameManager.getPhase();
        return List.of(
                "§7Phase: §f" + phase.name(),
                "§7Alive: §f" + gameManager.getAlivePlayers().size(),
                "§7Time: §f" + gameManager.getSecondsRemainingInPhase() + "s",
                "§7Your kills: §f" + gameManager.getKillsThisMatch(player.getUniqueId())
        );
    }
}
