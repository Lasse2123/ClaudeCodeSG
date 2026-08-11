package net.lasse.survivalgames.stats;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class StatsManager {

    private final Plugin plugin;
    private final File file;
    private final Map<UUID, PlayerStats> stats = new HashMap<>();

    public StatsManager(Plugin plugin, File file) {
        this.plugin = plugin;
        this.file = file;
    }

    public void load() {
        stats.clear();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (String key : yaml.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(key);
                String name = yaml.getString(key + ".name", "unknown");
                int kills = yaml.getInt(key + ".kills", 0);
                int wins = yaml.getInt(key + ".wins", 0);
                int gamesPlayed = yaml.getInt(key + ".games-played", 0);
                stats.put(uuid, new PlayerStats(uuid, name, kills, wins, gamesPlayed));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("Skipping invalid stats entry: " + key);
            }
        }
    }

    // Serializes and rewrites the WHOLE stats file, synchronously on the main thread, so it
    // is deliberately NOT called per stat change: a 24-player match end would otherwise do
    // ~25 sequential full-file writes inside a single tick. Durability comes from the
    // periodic autosave (startAutosave), one explicit flush at the end of each match
    // (GameManager.enterEnding), and onDisable. Worst case a crash loses one autosave window.
    // Deliberately runs on the main thread (see startAutosave) to avoid concurrent access to
    // the `stats` map from an async task.
    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (PlayerStats s : stats.values()) {
            String key = s.getUuid().toString();
            yaml.set(key + ".name", s.getName());
            yaml.set(key + ".kills", s.getKills());
            yaml.set(key + ".wins", s.getWins());
            yaml.set(key + ".games-played", s.getGamesPlayed());
        }
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save player stats: " + e.getMessage());
        }
    }

    public PlayerStats getStats(UUID uuid) {
        return stats.computeIfAbsent(uuid, id -> new PlayerStats(id, "unknown", 0, 0, 0));
    }

    public void updateName(UUID uuid, String name) {
        getStats(uuid).setName(name);
    }

    // The record* methods mutate in-memory state only; see save() for when the file is written.

    public void recordKill(UUID uuid) {
        getStats(uuid).addKill();
    }

    public void recordWin(UUID uuid) {
        getStats(uuid).addWin();
    }

    public void recordGamePlayed(UUID uuid) {
        getStats(uuid).addGamePlayed();
    }

    public List<PlayerStats> getTopByKills(int limit) {
        return topBy(Comparator.comparingInt(PlayerStats::getKills), limit);
    }

    public List<PlayerStats> getTopByWins(int limit) {
        return topBy(Comparator.comparingInt(PlayerStats::getWins), limit);
    }

    private List<PlayerStats> topBy(Comparator<PlayerStats> comparator, int limit) {
        List<PlayerStats> sorted = new ArrayList<>(stats.values());
        sorted.sort(comparator.reversed());
        return sorted.subList(0, Math.min(limit, sorted.size()));
    }

    // Runs on the main thread (not Asynchronously) so it never races with the synchronous
    // reads/writes to `stats` performed by event handlers and commands.
    public void startAutosave(long periodTicks) {
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::save, periodTicks, periodTicks);
    }
}
