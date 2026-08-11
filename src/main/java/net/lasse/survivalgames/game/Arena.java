package net.lasse.survivalgames.game;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

public class Arena {

    private final World world;
    private final List<Location> spawnPoints;
    private Location borderCenter;
    private final Location lobbyLocation;
    private final double borderSizeStart;
    private final double borderSizeMin;

    public Arena(World world, List<Location> spawnPoints, Location borderCenter,
                  Location lobbyLocation, double borderSizeStart, double borderSizeMin) {
        this.world = world;
        this.spawnPoints = spawnPoints;
        this.borderCenter = borderCenter;
        this.lobbyLocation = lobbyLocation;
        this.borderSizeStart = borderSizeStart;
        this.borderSizeMin = borderSizeMin;
    }

    public World getWorld() { return world; }
    public List<Location> getSpawnPoints() { return spawnPoints; }
    public Location getBorderCenter() { return borderCenter; }
    public void setBorderCenter(Location borderCenter) { this.borderCenter = borderCenter; }
    public Location getLobbyLocation() { return lobbyLocation; }
    public double getBorderSizeStart() { return borderSizeStart; }
    public double getBorderSizeMin() { return borderSizeMin; }

    public void addSpawnPoint(Location location) {
        spawnPoints.add(location);
    }

    public static Arena loadFromConfig(FileConfiguration config, Logger logger) {
        ConfigurationSection section = config.getConfigurationSection("arena");
        if (section == null) {
            logger.severe("Missing 'arena' section in config.yml.");
            return null;
        }

        String worldName = section.getString("world");
        World world = worldName == null ? null : Bukkit.getWorld(worldName);
        if (world == null) {
            logger.severe("Arena world '" + worldName + "' is not loaded or does not exist.");
            return null;
        }

        Location borderCenter = readLocation(section.getConfigurationSection("border-center"), world);
        if (borderCenter == null) {
            logger.severe("Arena 'border-center' is missing or invalid.");
            return null;
        }

        Location lobbyLocation = readLocation(section.getConfigurationSection("lobby-location"), world);
        if (lobbyLocation == null) {
            logger.severe("Arena 'lobby-location' is missing or invalid.");
            return null;
        }

        List<Location> spawnPoints = new ArrayList<>();
        List<Map<?, ?>> rawSpawns = section.getMapList("spawn-points");
        for (Map<?, ?> raw : rawSpawns) {
            Location loc = readLocationFromMap(raw, world);
            if (loc != null) {
                spawnPoints.add(loc);
            }
        }
        if (spawnPoints.isEmpty()) {
            logger.severe("Arena 'spawn-points' is empty or invalid.");
            return null;
        }

        double borderSizeStart = section.getDouble("border-size-start", 300.0);
        double borderSizeMin = section.getDouble("border-size-min", 20.0);

        return new Arena(world, spawnPoints, borderCenter, lobbyLocation, borderSizeStart, borderSizeMin);
    }

    private static Location readLocation(ConfigurationSection section, World world) {
        if (section == null) return null;
        Object x = section.get("x");
        Object y = section.get("y");
        Object z = section.get("z");
        if (!(x instanceof Number) || !(y instanceof Number) || !(z instanceof Number)) {
            return null;
        }
        return new Location(world, ((Number) x).doubleValue(), ((Number) y).doubleValue(), ((Number) z).doubleValue());
    }

    private static Location readLocationFromMap(Map<?, ?> map, World world) {
        Object x = map.get("x");
        Object y = map.get("y");
        Object z = map.get("z");
        if (!(x instanceof Number) || !(y instanceof Number) || !(z instanceof Number)) {
            return null;
        }
        return new Location(world, ((Number) x).doubleValue(), ((Number) y).doubleValue(), ((Number) z).doubleValue());
    }
}
