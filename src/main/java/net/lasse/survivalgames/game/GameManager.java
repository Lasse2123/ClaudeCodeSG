package net.lasse.survivalgames.game;

import net.lasse.survivalgames.kit.Kit;
import net.lasse.survivalgames.kit.KitManager;
import net.lasse.survivalgames.loot.ChestRefillService;
import net.lasse.survivalgames.stats.StatsManager;
import net.lasse.survivalgames.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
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
    private int deathmatchTimeoutSeconds;
    private int endingDisplaySeconds, resetDelaySeconds;
    private List<Integer> borderWarningSeconds = new ArrayList<>();

    private int secondsRemaining;
    private int activeElapsedSeconds;
    private int shrinkElapsedSeconds;
    private int deathmatchElapsedSeconds;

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
        // Hard cap on deathmatch length. Without it two survivors who both refuse to engage
        // would keep the state machine in DEATHMATCH forever, since nothing else advances it.
        this.deathmatchTimeoutSeconds = config.getInt("deathmatch-timeout-seconds", 120);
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

    /**
     * True only when the arena is configured and the player is standing in the arena's world.
     * Every rule this plugin enforces on players (block protection, damage cancelling) is
     * gated on this so the plugin is completely inert for players in other worlds — a server
     * running Survival Games alongside a survival/creative world must not have its blocks
     * frozen or its players made invulnerable by this plugin.
     */
    public boolean isInArena(Player player) {
        if (arena == null || player == null) return false;
        return player.getWorld().equals(arena.getWorld());
    }

    /** True for anyone this plugin is currently tracking: lobby, alive, or eliminated-spectating. */
    public boolean isInvolved(UUID uuid) {
        return waitingPlayers.contains(uuid) || isParticipant(uuid);
    }

    /**
     * Seconds left in the current phase. COUNTDOWN/GRACE/ENDING/RESETTING run off the plain
     * `secondsRemaining` counter; the three combat phases have no such counter, so their
     * remaining time is derived from the elapsed-second counters instead: ACTIVE counts down
     * to the border starting to shrink, BORDER_SHRINK counts down to the shrink finishing,
     * and DEATHMATCH counts down to the forced-ending timeout. WAITING has no deadline at all.
     */
    public int getSecondsRemainingInPhase() {
        return switch (phase) {
            case WAITING -> 0;
            case ACTIVE -> Math.max(0, borderShrinkStartSeconds - activeElapsedSeconds);
            case BORDER_SHRINK -> Math.max(0, borderShrinkDurationSeconds - shrinkElapsedSeconds);
            case DEATHMATCH -> Math.max(0, deathmatchTimeoutSeconds - deathmatchElapsedSeconds);
            default -> secondsRemaining;
        };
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
        // Defensive per-second net. The win condition is normally evaluated the instant a
        // death or disconnect happens, but any path that drops the alive count without going
        // through those handlers (or any combat phase entered with too few players already)
        // would otherwise stall the state machine forever. Re-checking here lets such a state
        // self-correct within one tick. If it did transition, skip this tick's phase handler
        // so the freshly-entered phase doesn't immediately lose a second off its timer.
        GamePhase phaseBefore = phase;
        checkWinCondition();
        if (phase != phaseBefore) return;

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
        // The player-count trigger for deathmatch applies during ACTIVE too, not just during
        // BORDER_SHRINK: a fast bloodbath should go straight to deathmatch rather than making
        // the last two survivors sit out the rest of ACTIVE plus a full border shrink first.
        if (aliveParticipants.size() <= deathmatchPlayerThreshold) {
            enterDeathmatch();
            return;
        }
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
        // Deathmatch normally ends via checkWinCondition() once the alive count drops to 1,
        // but two survivors who never engage each other would keep the match here forever.
        // `deathmatch-timeout-seconds` is the hard stop: when it elapses the match is ended
        // and a winner is declared from whoever is still alive (see pickWinner()).
        deathmatchElapsedSeconds++;
        if (deathmatchElapsedSeconds >= deathmatchTimeoutSeconds) {
            broadcast("Deathmatch time limit reached!");
            enterEnding();
        }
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
        deathmatchElapsedSeconds = 0;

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
            resetPlayerState(player);
            Kit kit = kitManager.getSelectedKit(uuid);
            kit.apply(player);
            i++;
        }

        chestRefillService.refillChestsInRegion(arena.getWorld(), arena.getBorderCenter(), arena.getBorderSizeStart() / 2.0);
        broadcast("Grace period! PvP is disabled for " + graceSeconds + " seconds.");
    }

    /**
     * Wipes everything about a player that could carry over from a previous match. Kit.apply()
     * only replaces inventory and armor, so without this a player who survived to the end of
     * the last match would start the next one on whatever health, hunger, XP, burning state
     * and potion effects (including another kit's buffs) they finished with. Called just
     * before the kit is applied so kit-granted effects survive the clear.
     */
    private void resetPlayerState(Player player) {
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        player.setHealth(maxHealth != null ? maxHealth.getValue() : 20.0);
        player.setFoodLevel(20);
        player.setSaturation(20f);
        player.setExhaustion(0f);
        player.setExp(0f);
        player.setLevel(0);
        player.setFireTicks(0);
        player.setFallDistance(0f);
        player.clearActivePotionEffects();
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
        deathmatchElapsedSeconds = 0;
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

        UUID winner = pickWinner();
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
        // recordKill/recordWin/recordGamePlayed only mutate memory; this is the one flush per
        // match, instead of a full-file rewrite per participant (see StatsManager.save()).
        statsManager.save();
    }

    /**
     * Picks the match winner from whoever is still alive. Normally exactly one player remains
     * and this is trivial. When the deathmatch timeout forces an ending with several players
     * still alive, the tiebreak is most kills this match; if that is still tied (or nobody has
     * a kill) the first alive UUID in iteration order wins — an arbitrary but deterministic
     * choice, preferred over declaring no winner so the match always produces a result.
     */
    private UUID pickWinner() {
        UUID best = null;
        int bestKills = -1;
        for (UUID uuid : aliveParticipants) {
            int kills = killsThisMatch.getOrDefault(uuid, 0);
            if (kills > bestKills) {
                bestKills = kills;
                best = uuid;
            }
        }
        return best;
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
