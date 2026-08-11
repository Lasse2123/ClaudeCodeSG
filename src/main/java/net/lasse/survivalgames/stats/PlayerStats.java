package net.lasse.survivalgames.stats;

import java.util.UUID;

public class PlayerStats {

    private final UUID uuid;
    private String name;
    private int kills;
    private int wins;
    private int gamesPlayed;

    public PlayerStats(UUID uuid, String name, int kills, int wins, int gamesPlayed) {
        this.uuid = uuid;
        this.name = name;
        this.kills = kills;
        this.wins = wins;
        this.gamesPlayed = gamesPlayed;
    }

    public UUID getUuid() { return uuid; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getKills() { return kills; }
    public void addKill() { kills++; }
    public int getWins() { return wins; }
    public void addWin() { wins++; }
    public int getGamesPlayed() { return gamesPlayed; }
    public void addGamePlayed() { gamesPlayed++; }

    public double getWinRate() {
        return gamesPlayed == 0 ? 0.0 : (double) wins / gamesPlayed;
    }
}
