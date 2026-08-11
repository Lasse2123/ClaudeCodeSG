package net.lasse.survivalgames.game;

import net.lasse.survivalgames.kit.Kit;
import net.lasse.survivalgames.kit.KitManager;
import net.lasse.survivalgames.loot.ChestRefillService;
import net.lasse.survivalgames.stats.StatsManager;
import net.lasse.survivalgames.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Drives the whole match as an 8-phase state machine off a 1-second repeating task:
 * WAITING -> COUNTDOWN -> GRACE -> ACTIVE -> BORDER_SHRINK -> DEATHMATCH -> ENDING -> RESETTING -> WAITING.
 * Each phase has an `enterX()` transition method and a `tickX()` per-second handler. Timers
 * are plain second-counters decremented once per tick rather than wall-clock timestamps, so
 * a server hiccup that delays a tick just delays the phase by the same amount instead of the
 * phase silently "catching up" and skipping a chunk of countdown/grace/shrink time.
 */
public class GameManager {

    private final Plugin plugin;
    private final KitManager kitManager;
    private final ChestRefillService chestRefillService;
    private final StatsManager statsManager;

    private Arena arena;
    private BorderController borderController;

    private GamePhase phase = GamePhase.WAITING;
    private final Set<UUID> waitingPlayers = new LinkedHashSet<>();
    private final Set<UUID> aliveParticipants = new HashSet<>();
    private final Set<UUID> eliminatedParticipants = new HashSet<>();
    private final Map<UUID, Integer> killsThisMatch = new HashMap<>();

    private int minPlayers, maxPlayers;
    private int countdownSeconds, graceSeconds;
    private int borderShrinkStartSeconds, borderShrinkDurationSeconds;
    private int deathmatchPlayerThreshold;
    private int endingDisplaySeconds, resetDelaySeconds;
    private List<Integer> borderWarningSeconds = new ArrayList<>();

    private int secondsRemaining;
    private int activeElapsedSeconds;
    private int shrinkElapsedSeconds;

    private BukkitTask tickTask;

    public GameManager(Plugin plugin, KitManager kitManager, ChestRefillService chestRefillService,
                        StatsManager statsManager, Arena arena) {
        this.plugin = plugin;
        this.kitManager = kitManager;
        this.chestRefillService = chestRefillService;
        this.statsManager = statsManager;
        this.arena = arena;
        this.borderController = arena == null ? null : new BorderController(arena);
    }

    public void loadTimings(FileConfiguration config) {
        this.minPlayers = config.getInt("min-players", 4);
        this.maxPlayers = config.getInt("max-players", 24);
        this.countdownSeconds = config.getInt("countdown-seconds", 30);
        this.graceSeconds = config.getInt("grace-seconds", 30);
        this.borderShrinkStartSeconds = config.getInt("border-shrink-start-seconds", 300);
        this.borderShrinkDurationSeconds = config.getInt("border-shrink-duration-seconds", 300);
        this.deathmatchPlayerThreshold = config.getInt("deathmatch-player-threshold", 2);
        this.endingDisplaySeconds = config.getInt("ending-display-seconds", 10);
        this.resetDelaySeconds = config.getInt("reset-delay-seconds", 10);
        this.borderWarningSeconds = config.getIntegerList("border-warning-seconds");
        if (this.borderWarningSeconds.isEmpty()) {
            this.borderWarningSeconds = Arrays.asList(60, 30, 10);
        }
    }

    public void updateArena(Arena arena) {
        this.arena = arena;
        this.borderController = arena == null ? null : new BorderController(arena);
    }

    public boolean isArenaValid() {
        return arena != null;
    }

    public Arena getArena() {
        return arena;
    }

    public void start() {
        if (tickTask != null) return;
        tickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void stop() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
    }

    public GamePhase getPhase() {
        return phase;
    }

    // ---- player membership ----

    public boolean addPlayer(Player player) {
        if (phase != GamePhase.WAITING && phase != GamePhase.COUNTDOWN) return false;
        if (waitingPlayers.size() >= maxPlayers) return false;
        return waitingPlayers.add(player.getUniqueId());
    }

    public boolean removePlayer(Player player) {
        boolean removed = waitingPlayers.remove(player.getUniqueId());
        if (removed && phase == GamePhase.COUNTDOWN && waitingPlayers.size() < minPlayers) {
            enterWaiting();
        }
        return removed;
    }

    public boolean isParticipant(UUID uuid) {
        return aliveParticipants.contains(uuid) || eliminatedParticipants.contains(uuid);
    }

    public boolean isAlive(UUID uuid) {
        return aliveParticipants.contains(uuid);
    }

    public boolean isEliminated(UUID uuid) {
        return eliminatedParticipants.contains(uuid);
    }

    public Set<UUID> getAlivePlayers() {
        return Collections.unmodifiableSet(aliveParticipants);
    }

    public Set<UUID> getWaitingPlayers() {
        return Collections.unmodifiableSet(waitingPlayers);
    }

    public boolean isCombatPhase() {
        return phase == GamePhase.ACTIVE || phase == GamePhase.BORDER_SHRINK || phase == GamePhase.DEATHMATCH;
    }

    public boolean isMatchInProgress() {
        return phase == GamePhase.GRACE || isCombatPhase();
    }

    public int getSecondsRemainingInPhase() {
        return secondsRemaining;
    }

    // ---- admin controls ----

    public boolean forceStart() {
        if (phase != GamePhase.WAITING) return false;
        if (!isArenaValid()) return false;
        if (waitingPlayers.isEmpty()) return false;
        enterCountdown();
        return true;
    }

    public void forceStop() {
        if (phase == GamePhase.WAITING) return;
        enterResetting();
    }

    // ---- death / disconnect handling ----

    public void handleDeath(Player victim, Player killer) {
        UUID victimId = victim.getUniqueId();
        if (!aliveParticipants.remove(victimId)) return;
        eliminatedParticipants.add(victimId);

        if (killer != null && !killer.getUniqueId().equals(victimId) && isParticipant(killer.getUniqueId())) {
            statsManager.recordKill(killer.getUniqueId());
            killsThisMatch.merge(killer.getUniqueId(), 1, Integer::sum);
        }

        checkWinCondition();
    }

    public int getKillsThisMatch(UUID uuid) {
        return killsThisMatch.getOrDefault(uuid, 0);
    }

    public void handleDisconnect(UUID uuid) {
        waitingPlayers.remove(uuid);
        if (aliveParticipants.remove(uuid)) {
            eliminatedParticipants.add(uuid);
            checkWinCondition();
        }
    }

    // A match ends the instant one or zero participants remain alive, checked after every
    // death/disconnect rather than waiting for the next tick, so the game doesn't sit in a
    // "finished" state for up to a second with the wrong phase showing on the scoreboard.
    private void checkWinCondition() {
        if (!isMatchInProgress()) return;
        if (aliveParticipants.size() <= 1) {
            enterEnding();
        }
    }

    // ---- tick dispatch ----

    private void tick() {
        switch (phase) {
            case WAITING -> tickWaiting();
            case COUNTDOWN -> tickCountdown();
            case GRACE -> tickGrace();
            case ACTIVE -> tickActive();
            case BORDER_SHRINK -> tickBorderShrink();
            case DEATHMATCH -> tickDeathmatch();
            case ENDING -> tickEnding();
            case RESETTING -> tickResetting();
        }
    }

    private void tickWaiting() {
        if (isArenaValid() && waitingPlayers.size() >= minPlayers) {
            enterCountdown();
        }
    }

    private void tickCountdown() {
        if (waitingPlayers.size() < minPlayers) {
            enterWaiting();
            return;
        }
        secondsRemaining--;
        if (secondsRemaining == 10 || secondsRemaining == 5 || (secondsRemaining > 0 && secondsRemaining <= 3)) {
            broadcast("Match starting in " + secondsRemaining + "...");
        }
        if (secondsRemaining <= 0) {
            enterGrace();
        }
    }

    private void tickGrace() {
        secondsRemaining--;
        if (secondsRemaining <= 0) {
            enterActive();
        }
    }

    private void tickActive() {
        activeElapsedSeconds++;
        if (activeElapsedSeconds >= borderShrinkStartSeconds) {
            enterBorderShrink();
        }
    }

    private void tickBorderShrink() {
        shrinkElapsedSeconds++;
        int remaining = borderShrinkDurationSeconds - shrinkElapsedSeconds;
        if (borderWarningSeconds.contains(remaining)) {
            broadcast("Border finishes shrinking in " + remaining + " seconds!");
        }
        // Deathmatch triggers on whichever comes first: the border finishing its shrink, or
        // the alive count dropping to the configured threshold (a near-empty border with 6
        // players left would otherwise drag on with nobody to fight over the remaining space).
        if (shrinkElapsedSeconds >= borderShrinkDurationSeconds || aliveParticipants.size() <= deathmatchPlayerThreshold) {
            enterDeathmatch();
        }
    }

    private void tickDeathmatch() {
        // No timer here: deathmatch just runs until checkWinCondition() (invoked from
        // handleDeath/handleDisconnect) drops the alive count to 1.
    }

    private void tickEnding() {
        secondsRemaining--;
        if (secondsRemaining <= 0) {
            enterResetting();
        }
    }

    private void tickResetting() {
        secondsRemaining--;
        if (secondsRemaining <= 0) {
            enterWaiting();
        }
    }

    // ---- phase transitions ----

    private void enterWaiting() {
        phase = GamePhase.WAITING;
    }

    private void enterCountdown() {
        phase = GamePhase.COUNTDOWN;
        secondsRemaining = countdownSeconds;
        broadcast("Enough players! Match starts in " + countdownSeconds + " seconds.");
    }

    // Teleport + kit + chest-refill all happen here, at the very end of countdown, so no
    // player can pre-position or loot before the match officially begins.
    private void enterGrace() {
        phase = GamePhase.GRACE;
        secondsRemaining = graceSeconds;
        aliveParticipants.clear();
        eliminatedParticipants.clear();
        killsThisMatch.clear();
        activeElapsedSeconds = 0;
        shrinkElapsedSeconds = 0;

        borderController.resetToStart();

        List<Location> spawns = arena.getSpawnPoints();
        int i = 0;
        for (UUID uuid : waitingPlayers) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) continue;
            aliveParticipants.add(uuid);
            Location spawn = spawns.get(i % spawns.size());
            player.teleport(spawn);
            player.setGameMode(GameMode.SURVIVAL);
            Kit kit = kitManager.getSelectedKit(uuid);
            kit.apply(player);
            i++;
        }

        chestRefillService.refillChestsInRegion(arena.getWorld(), arena.getBorderCenter(), arena.getBorderSizeStart() / 2.0);
        broadcast("Grace period! PvP is disabled for " + graceSeconds + " seconds.");
    }

    private void enterActive() {
        phase = GamePhase.ACTIVE;
        broadcast("PvP is now enabled! Border will begin shrinking in " + borderShrinkStartSeconds + " seconds.");
    }

    private void enterBorderShrink() {
        phase = GamePhase.BORDER_SHRINK;
        shrinkElapsedSeconds = 0;
        borderController.beginShrink(arena.getBorderSizeMin(), borderShrinkDurationSeconds);
        broadcast("The border is shrinking!");
    }

    // Survivors are placed evenly around a ring instead of stacked at the exact center, so
    // nobody spawns already touching an opponent (or already outside the shrunk border).
    private void enterDeathmatch() {
        phase = GamePhase.DEATHMATCH;
        Location center = arena.getBorderCenter();
        double ringRadius = Math.max(3.0, arena.getBorderSizeMin() / 4.0);
        int count = Math.max(1, aliveParticipants.size());
        int i = 0;
        for (UUID uuid : aliveParticipants) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) continue;
            double angle = (2 * Math.PI / count) * i;
            double x = center.getX() + ringRadius * Math.cos(angle);
            double z = center.getZ() + ringRadius * Math.sin(angle);
            int y = center.getWorld().getHighestBlockYAt((int) x, (int) z) + 1;
            player.teleport(new Location(center.getWorld(), x, y, z));
            i++;
        }
        broadcast("Sudden death! Last one standing wins.");
    }

    private void enterEnding() {
        phase = GamePhase.ENDING;
        secondsRemaining = endingDisplaySeconds;

        UUID winner = aliveParticipants.isEmpty() ? null : aliveParticipants.iterator().next();
        if (winner != null) {
            statsManager.recordWin(winner);
            Player winnerPlayer = Bukkit.getPlayer(winner);
            broadcast((winnerPlayer != null ? winnerPlayer.getName() : "Someone") + " has won the game!");
        } else {
            broadcast("The match ended with no winner.");
        }

        Set<UUID> allParticipants = new HashSet<>(aliveParticipants);
        allParticipants.addAll(eliminatedParticipants);
        for (UUID uuid : allParticipants) {
            statsManager.recordGamePlayed(uuid);
        }
    }

    private void enterResetting() {
        phase = GamePhase.RESETTING;
        secondsRemaining = resetDelaySeconds;

        if (arena != null) {
            borderController.resetToStart();
            chestRefillService.clearChestsInRegion(arena.getWorld(), arena.getBorderCenter(), arena.getBorderSizeStart() / 2.0);
        }

        Set<UUID> allParticipants = new HashSet<>(aliveParticipants);
        allParticipants.addAll(eliminatedParticipants);
        allParticipants.addAll(waitingPlayers);
        for (UUID uuid : allParticipants) {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) continue;
            player.setGameMode(GameMode.ADVENTURE);
            if (arena != null) {
                player.teleport(arena.getLobbyLocation());
            }
        }

        waitingPlayers.clear();
        aliveParticipants.clear();
        eliminatedParticipants.clear();
        kitManager.clearSelections();
    }

    private void broadcast(String message) {
        Set<UUID> all = new HashSet<>(waitingPlayers);
        all.addAll(aliveParticipants);
        all.addAll(eliminatedParticipants);
        for (UUID uuid : all) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                Messages.send(player, message);
            }
        }
    }
}
