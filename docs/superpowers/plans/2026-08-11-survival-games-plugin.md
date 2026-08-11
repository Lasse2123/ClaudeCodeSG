# Survival Games Plugin Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a standalone Paper/Purpur 1.21.x plugin implementing a full GommeHD-style Survival Games minigame: lobby → countdown → grace → active PvP → shrinking border → deathmatch → winner → reset, with kits, auto-refilling loot chests, persistent YAML stats, a leaderboard command, and a live sidebar scoreboard.

**Architecture:** A single Maven module (`net.lasse:survivalgames`) depending only on the Paper API (provided scope). A `GameManager` state machine drives an 8-phase game loop off a 1-second repeating Bukkit task. Config-driven `Arena`, `KitManager`, and `LootTable` are loaded at startup and on `/sg reload`. `StatsManager` persists per-player stats to `playerstats.yml`. No database, no external dependencies beyond the Paper API, no unit-test framework — see spec for reasoning.

**Tech Stack:** Java 21, Maven, Paper API `1.21.4-R0.1-SNAPSHOT` (provided scope only).

## Global Constraints

- Target Purpur 1.21.x; compile against Paper API 1.21.4-R0.1-SNAPSHOT, `api-version: '1.21'` in plugin.yml.
- No dependencies beyond the Paper API — no shading, no test framework, no database driver.
- Storage is YAML only (`playerstats.yml`), per the approved design spec's reasoning.
- Single fixed arena via config — no map voting.
- No GUI kit selector, no cosmetics/chat formatting/economy — chat-command kit selection only.
- Comment complex logic: the phase state machine and the border-shrink/deathmatch math must carry inline comments explaining the *why*, not the *what*.
- No unit-test framework is added. Verification per task is `mvn -q package` compiling cleanly. The final task is a manual end-to-end checklist run on a real Purpur 1.21.x server — this is the acceptance test for the whole plan, not optional.
- `Registry.ENCHANTMENT`, `Registry.POTION_EFFECT_TYPE`, and `Registry.POTION` are used for enchantment/potion-effect/potion-type lookups (Paper's post-1.20.5 registry API) rather than deprecated static enum fields. If any of these three exact field names don't resolve against the actually-resolved Paper snapshot, check the Paper Javadoc for the current registry field name and substitute — the lookup pattern (`Registry.X.get(NamespacedKey.minecraft(key))`) stays the same.
- Package root for all Java files: `net.lasse.survivalgames`.
- Maven project lives at the repository root (`pom.xml`, `src/main/...`) — this is the only project in the repo.

---

### Task 1: Project scaffold

**Files:**
- Create: `pom.xml`
- Create: `.gitignore`
- Create: `src/main/resources/plugin.yml`
- Create: `src/main/java/net/lasse/survivalgames/SurvivalGamesPlugin.java`

**Interfaces:**
- Produces: `SurvivalGamesPlugin` (extends `org.bukkit.plugin.java.JavaPlugin`) — later tasks will expand `onEnable`/`onDisable`/add a `reloadConfigAndManagers()` method, but the class must exist and load now.

- [ ] **Step 1: Create `pom.xml`**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>

  <groupId>net.lasse</groupId>
  <artifactId>survivalgames</artifactId>
  <version>1.0.0</version>
  <packaging>jar</packaging>

  <properties>
    <maven.compiler.release>21</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
  </properties>

  <repositories>
    <repository>
      <id>papermc</id>
      <url>https://repo.papermc.io/repository/maven-public/</url>
    </repository>
  </repositories>

  <dependencies>
    <dependency>
      <groupId>io.papermc.paper</groupId>
      <artifactId>paper-api</artifactId>
      <version>1.21.4-R0.1-SNAPSHOT</version>
      <scope>provided</scope>
    </dependency>
  </dependencies>

  <build>
    <finalName>${project.artifactId}-${project.version}</finalName>
    <plugins>
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-compiler-plugin</artifactId>
        <version>3.13.0</version>
      </plugin>
    </plugins>
  </build>
</project>
```

- [ ] **Step 2: Create `.gitignore`**

```
target/
.idea/
*.iml
.vscode/
```

- [ ] **Step 3: Create `src/main/resources/plugin.yml`**

```yaml
name: SurvivalGames
version: '1.0.0'
main: net.lasse.survivalgames.SurvivalGamesPlugin
api-version: '1.21'
author: Lasse
description: A GommeHD-style Survival Games minigame with kits, shrinking border, loot chests, and persistent stats.

commands:
  sg:
    description: Survival Games commands
    usage: /<command> <join|leave|kit|leaderboard|start|stop|setspawn|setborder|reload>

permissions:
  survivalgames.admin:
    description: Allows use of Survival Games admin commands (start, stop, setspawn, setborder, reload)
    default: op
```

- [ ] **Step 4: Create `src/main/java/net/lasse/survivalgames/SurvivalGamesPlugin.java`**

```java
package net.lasse.survivalgames;

import org.bukkit.plugin.java.JavaPlugin;

public class SurvivalGamesPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getLogger().info("SurvivalGames enabled.");
    }

    @Override
    public void onDisable() {
        getLogger().info("SurvivalGames disabled.");
    }
}
```

- [ ] **Step 5: Verify it compiles and packages**

Run: `mvn -q package`
Expected: `BUILD SUCCESS`, and `target/survivalgames-1.0.0.jar` exists.

- [ ] **Step 6: Commit**

```bash
git add pom.xml .gitignore src/main/resources/plugin.yml src/main/java/net/lasse/survivalgames/SurvivalGamesPlugin.java
git commit -m "Scaffold SurvivalGames Maven plugin project"
```

---

### Task 2: Config defaults + utility classes

**Files:**
- Create: `src/main/resources/config.yml`
- Create: `src/main/java/net/lasse/survivalgames/util/Messages.java`
- Create: `src/main/java/net/lasse/survivalgames/util/ItemBuilder.java`

**Interfaces:**
- Produces: `Messages.send(CommandSender, String)`, `Messages.color(String)`.
- Produces: `ItemBuilder` — constructor `ItemBuilder(Material)`, methods `name(String)`, `enchant(Enchantment, int)`, `basePotionType(PotionType)`, `build()`; static `ItemBuilder.intOrDefault(Object, int)`; static `ItemBuilder.fromMap(Map<?,?> data, Logger logger)` — builds an item's *identity* (material/name/enchants/potion type) from a raw YAML map, always at amount 1. Callers set amount themselves. Returns `null` (and logs a warning) if `material` is missing/invalid.

- [ ] **Step 1: Create `src/main/resources/config.yml`**

```yaml
# ================= Player limits =================
min-players: 4
max-players: 24

# ================= Timing (all in seconds) =================
countdown-seconds: 30
grace-seconds: 30
border-shrink-start-seconds: 300
border-shrink-duration-seconds: 300
border-warning-seconds: [60, 30, 10]
deathmatch-player-threshold: 2
ending-display-seconds: 10
reset-delay-seconds: 10
autosave-minutes: 5

# ================= Arena =================
# Fixed arena, no map voting. Spawn points should cover max-players; the plugin
# cycles through the list if there are more players than spawn points.
arena:
  world: "world"
  border-center:
    x: 0.0
    y: 100.0
    z: 0.0
  lobby-location:
    x: 0.0
    y: 100.0
    z: 0.0
  border-size-start: 300.0
  border-size-min: 20.0
  spawn-points:
    - {x: 100.0, y: 70.0, z: 0.0}
    - {x: 86.6, y: 70.0, z: 50.0}
    - {x: 50.0, y: 70.0, z: 86.6}
    - {x: 0.0, y: 70.0, z: 100.0}
    - {x: -50.0, y: 70.0, z: 86.6}
    - {x: -86.6, y: 70.0, z: 50.0}
    - {x: -100.0, y: 70.0, z: 0.0}
    - {x: -86.6, y: 70.0, z: -50.0}
    - {x: -50.0, y: 70.0, z: -86.6}
    - {x: 0.0, y: 70.0, z: -100.0}
    - {x: 50.0, y: 70.0, z: -86.6}
    - {x: 86.6, y: 70.0, z: -50.0}

# ================= Kits =================
# Selected via /sg kit <id> before a match starts. Players who don't pick get default-kit.
default-kit: fighter
kits:
  fighter:
    display-name: "Fighter"
    items:
      - {material: IRON_SWORD, amount: 1}
      - {material: LEATHER_CHESTPLATE, amount: 1}
      - {material: LEATHER_LEGGINGS, amount: 1}
      - {material: GOLDEN_APPLE, amount: 2}
    effects: []
  archer:
    display-name: "Archer"
    items:
      - {material: BOW, amount: 1}
      - {material: ARROW, amount: 16}
      - {material: LEATHER_HELMET, amount: 1}
      - {material: LEATHER_CHESTPLATE, amount: 1}
      - {material: LEATHER_LEGGINGS, amount: 1}
      - {material: LEATHER_BOOTS, amount: 1}
      - {material: IRON_SWORD, amount: 1}
    effects: []
  tank:
    display-name: "Tank"
    items:
      - {material: CHAINMAIL_HELMET, amount: 1}
      - {material: CHAINMAIL_CHESTPLATE, amount: 1}
      - {material: CHAINMAIL_LEGGINGS, amount: 1}
      - {material: CHAINMAIL_BOOTS, amount: 1}
      - {material: STONE_SWORD, amount: 1}
      - {material: GOLDEN_APPLE, amount: 1}
    effects: []
  assassin:
    display-name: "Assassin"
    items:
      - {material: IRON_SWORD, amount: 1}
      - {material: LEATHER_BOOTS, amount: 1, enchant: {feather_falling: 4}}
    effects:
      - {type: invisibility, duration-seconds: 30, amplifier: 0}
  support:
    display-name: "Support"
    items:
      - {material: LEATHER_HELMET, amount: 1}
      - {material: LEATHER_CHESTPLATE, amount: 1}
      - {material: LEATHER_LEGGINGS, amount: 1}
      - {material: LEATHER_BOOTS, amount: 1}
      - {material: WOODEN_SWORD, amount: 1}
      - {material: SPLASH_POTION, amount: 2, potion-effect: healing}
      - {material: COOKED_BEEF, amount: 8}
    effects: []

# ================= Loot =================
# Chests already placed in the arena map are auto-detected and refilled at match start.
loot:
  common-chance: 0.70
  rolls-per-chest:
    min: 3
    max: 6
  common-items:
    - {material: BREAD, amount: {min: 1, max: 3}}
    - {material: COOKED_BEEF, amount: {min: 1, max: 2}}
    - {material: ARROW, amount: {min: 2, max: 6}}
    - {material: LEATHER_CHESTPLATE, amount: {min: 1, max: 1}}
    - {material: LEATHER_LEGGINGS, amount: {min: 1, max: 1}}
    - {material: STONE_SWORD, amount: {min: 1, max: 1}}
    - {material: WOODEN_AXE, amount: {min: 1, max: 1}}
    - {material: OAK_LOG, amount: {min: 2, max: 8}}
  rare-items:
    - {material: DIAMOND_SWORD, amount: {min: 1, max: 1}}
    - {material: IRON_CHESTPLATE, amount: {min: 1, max: 1}}
    - {material: IRON_LEGGINGS, amount: {min: 1, max: 1}}
    - {material: GOLDEN_APPLE, amount: {min: 1, max: 1}}
    - {material: BOW, amount: {min: 1, max: 1}}
    - {material: SPLASH_POTION, amount: {min: 1, max: 1}, potion-effect: healing}
    - {material: ENDER_PEARL, amount: {min: 1, max: 2}}
```

- [ ] **Step 2: Create `src/main/java/net/lasse/survivalgames/util/Messages.java`**

```java
package net.lasse.survivalgames.util;

import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

public class Messages {

    private static final String PREFIX = ChatColor.GOLD + "[SG] " + ChatColor.RESET;

    private Messages() {}

    public static void send(CommandSender sender, String message) {
        sender.sendMessage(PREFIX + ChatColor.translateAlternateColorCodes('&', message));
    }

    public static String color(String message) {
        return ChatColor.translateAlternateColorCodes('&', message);
    }
}
```

- [ ] **Step 3: Create `src/main/java/net/lasse/survivalgames/util/ItemBuilder.java`**

```java
package net.lasse.survivalgames.util;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.Map;
import java.util.logging.Logger;

public class ItemBuilder {

    private final ItemStack item;

    public ItemBuilder(Material material) {
        this.item = new ItemStack(material);
    }

    public ItemBuilder name(String name) {
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(name);
        item.setItemMeta(meta);
        return this;
    }

    public ItemBuilder enchant(Enchantment enchantment, int level) {
        item.addUnsafeEnchantment(enchantment, level);
        return this;
    }

    public ItemBuilder basePotionType(PotionType potionType) {
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof PotionMeta potionMeta) {
            potionMeta.setBasePotionType(potionType);
            item.setItemMeta(potionMeta);
        }
        return this;
    }

    public ItemStack build() {
        return item;
    }

    public static int intOrDefault(Object value, int def) {
        return value instanceof Number ? ((Number) value).intValue() : def;
    }

    /**
     * Builds an item's identity (material/name/enchants/potion type) from a raw YAML map.
     * Amount is always left at 1 here; callers own amount semantics (kits use a flat count,
     * loot uses a min/max roll range), so this method deliberately ignores "amount".
     */
    public static ItemStack fromMap(Map<?, ?> data, Logger logger) {
        Object materialObj = data.get("material");
        if (materialObj == null) {
            logger.warning("Item config entry missing 'material', skipping.");
            return null;
        }
        Material material;
        try {
            material = Material.valueOf(String.valueOf(materialObj).toUpperCase());
        } catch (IllegalArgumentException e) {
            logger.warning("Unknown material '" + materialObj + "', skipping.");
            return null;
        }

        ItemBuilder builder = new ItemBuilder(material);

        Object nameObj = data.get("name");
        if (nameObj != null) {
            builder.name(String.valueOf(nameObj));
        }

        Object enchantObj = data.get("enchant");
        if (enchantObj instanceof Map<?, ?> enchantMap) {
            for (Map.Entry<?, ?> entry : enchantMap.entrySet()) {
                String key = String.valueOf(entry.getKey()).toLowerCase();
                Enchantment enchantment = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(key));
                if (enchantment == null) {
                    logger.warning("Unknown enchantment '" + key + "', skipping.");
                    continue;
                }
                builder.enchant(enchantment, intOrDefault(entry.getValue(), 1));
            }
        }

        Object potionObj = data.get("potion-effect");
        if (potionObj != null) {
            String potionKey = String.valueOf(potionObj).toLowerCase();
            PotionType potionType = Registry.POTION.get(NamespacedKey.minecraft(potionKey));
            if (potionType == null) {
                logger.warning("Unknown potion type '" + potionKey + "', skipping.");
            } else {
                builder.basePotionType(potionType);
            }
        }

        return builder.build();
    }
}
```

- [ ] **Step 4: Verify it compiles**

Run: `mvn -q package`
Expected: `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add src/main/resources/config.yml src/main/java/net/lasse/survivalgames/util/
git commit -m "Add default config.yml and ItemBuilder/Messages utilities"
```

---

### Task 3: Game data models (GamePhase, Arena)

**Files:**
- Create: `src/main/java/net/lasse/survivalgames/game/GamePhase.java`
- Create: `src/main/java/net/lasse/survivalgames/game/Arena.java`

**Interfaces:**
- Consumes: nothing from earlier tasks (pure Bukkit API).
- Produces: `GamePhase` enum with values `WAITING, COUNTDOWN, GRACE, ACTIVE, BORDER_SHRINK, DEATHMATCH, ENDING, RESETTING`.
- Produces: `Arena` — constructor `Arena(World, List<Location> spawnPoints, Location borderCenter, Location lobbyLocation, double borderSizeStart, double borderSizeMin)`; getters `getWorld()`, `getSpawnPoints()`, `getBorderCenter()`, `setBorderCenter(Location)`, `getLobbyLocation()`, `getBorderSizeStart()`, `getBorderSizeMin()`; `addSpawnPoint(Location)`; static `Arena.loadFromConfig(FileConfiguration config, Logger logger)` returning `null` (and logging `SEVERE`) if the `arena` section, world, border-center, lobby-location, or spawn-points are missing/invalid.

- [ ] **Step 1: Create `src/main/java/net/lasse/survivalgames/game/GamePhase.java`**

```java
package net.lasse.survivalgames.game;

public enum GamePhase {
    WAITING,
    COUNTDOWN,
    GRACE,
    ACTIVE,
    BORDER_SHRINK,
    DEATHMATCH,
    ENDING,
    RESETTING
}
```

- [ ] **Step 2: Create `src/main/java/net/lasse/survivalgames/game/Arena.java`**

```java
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
        return new Location(world, section.getDouble("x"), section.getDouble("y"), section.getDouble("z"));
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
```

- [ ] **Step 3: Verify it compiles**

Run: `mvn -q package`
Expected: `BUILD SUCCESS`.

- [ ] **Step 4: Commit**

```bash
git add src/main/java/net/lasse/survivalgames/game/
git commit -m "Add GamePhase enum and Arena config-loading model"
```

---

### Task 4: Stats (PlayerStats, StatsManager)

**Files:**
- Create: `src/main/java/net/lasse/survivalgames/stats/PlayerStats.java`
- Create: `src/main/java/net/lasse/survivalgames/stats/StatsManager.java`

**Interfaces:**
- Consumes: nothing from earlier tasks.
- Produces: `PlayerStats` — constructor `PlayerStats(UUID, String name, int kills, int wins, int gamesPlayed)`; `getUuid()`, `getName()`, `setName(String)`, `getKills()`, `addKill()`, `getWins()`, `addWin()`, `getGamesPlayed()`, `addGamePlayed()`, `getWinRate()` (0.0 if `gamesPlayed==0`).
- Produces: `StatsManager` — constructor `StatsManager(Plugin, File file)`; `load()`, `save()`, `getStats(UUID)` (creates a zeroed entry if absent), `updateName(UUID, String)`, `recordKill(UUID)`, `recordWin(UUID)`, `recordGamePlayed(UUID)`, `getTopByKills(int limit)`, `getTopByWins(int limit)` (both `List<PlayerStats>`, descending), `startAutosave(long periodTicks)`.

Storage format in `playerstats.yml`: one top-level key per UUID string, with `name`, `kills`, `wins`, `games-played` children — matches the design spec's YAML storage decision.

- [ ] **Step 1: Create `src/main/java/net/lasse/survivalgames/stats/PlayerStats.java`**

```java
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
```

- [ ] **Step 2: Create `src/main/java/net/lasse/survivalgames/stats/StatsManager.java`**

```java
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

    // Called on every stat change plus a periodic autosave, so a crash loses at most a
    // few seconds of data. Deliberately runs on the main thread (see startAutosave) to
    // avoid concurrent access to the `stats` map from an async task.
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

    public void recordKill(UUID uuid) {
        getStats(uuid).addKill();
        save();
    }

    public void recordWin(UUID uuid) {
        getStats(uuid).addWin();
        save();
    }

    public void recordGamePlayed(UUID uuid) {
        getStats(uuid).addGamePlayed();
        save();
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
```

- [ ] **Step 3: Verify it compiles**

Run: `mvn -q package`
Expected: `BUILD SUCCESS`.

- [ ] **Step 4: Commit**

```bash
git add src/main/java/net/lasse/survivalgames/stats/
git commit -m "Add PlayerStats model and YAML-backed StatsManager"
```

---

### Task 5: Kit system (Kit, KitManager)

**Files:**
- Create: `src/main/java/net/lasse/survivalgames/kit/Kit.java`
- Create: `src/main/java/net/lasse/survivalgames/kit/KitManager.java`

**Interfaces:**
- Consumes: `ItemBuilder.fromMap(Map<?,?>, Logger)` and `ItemBuilder.intOrDefault(Object, int)` from Task 2.
- Produces: `Kit` — constructor `Kit(String id, String displayName, List<ItemStack> items, List<PotionEffect> effects)`; `getId()`, `getDisplayName()`, `apply(Player)` (clears inventory + armor slots, equips armor pieces by material-name suffix, adds remaining items, applies potion effects).
- Produces: `KitManager` — constructor `KitManager(Logger logger)`; `load(FileConfiguration config)` (reads `default-kit` and `kits.*` sections); `getKit(String id)`, `getDefaultKit()`, `getKits()` (`Collection<Kit>`), `setPlayerKit(UUID, String kitId)` (returns `false` if kit unknown), `getSelectedKit(UUID)` (falls back to default kit), `clearSelections()`.

- [ ] **Step 1: Create `src/main/java/net/lasse/survivalgames/kit/Kit.java`**

```java
package net.lasse.survivalgames.kit;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;

import java.util.List;

public class Kit {

    private final String id;
    private final String displayName;
    private final List<ItemStack> items;
    private final List<PotionEffect> effects;

    public Kit(String id, String displayName, List<ItemStack> items, List<PotionEffect> effects) {
        this.id = id;
        this.displayName = displayName;
        this.items = items;
        this.effects = effects;
    }

    public String getId() { return id; }
    public String getDisplayName() { return displayName; }

    public void apply(Player player) {
        PlayerInventory inv = player.getInventory();
        inv.clear();
        inv.setHelmet(null);
        inv.setChestplate(null);
        inv.setLeggings(null);
        inv.setBoots(null);

        // Armor pieces are identified by material-name suffix rather than a config flag,
        // since Bukkit's Material enum names are consistent (e.g. IRON_HELMET) and this
        // keeps the config format simple (just a flat items list per kit).
        for (ItemStack item : items) {
            ItemStack clone = item.clone();
            String name = clone.getType().name();
            if (name.endsWith("_HELMET")) {
                inv.setHelmet(clone);
            } else if (name.endsWith("_CHESTPLATE")) {
                inv.setChestplate(clone);
            } else if (name.endsWith("_LEGGINGS")) {
                inv.setLeggings(clone);
            } else if (name.endsWith("_BOOTS")) {
                inv.setBoots(clone);
            } else {
                inv.addItem(clone);
            }
        }

        for (PotionEffect effect : effects) {
            player.addPotionEffect(effect);
        }
    }
}
```

- [ ] **Step 2: Create `src/main/java/net/lasse/survivalgames/kit/KitManager.java`**

```java
package net.lasse.survivalgames.kit;

import net.lasse.survivalgames.util.ItemBuilder;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

public class KitManager {

    private final Logger logger;
    private final Map<String, Kit> kits = new LinkedHashMap<>();
    private final Map<UUID, String> selections = new HashMap<>();
    private String defaultKitId;

    public KitManager(Logger logger) {
        this.logger = logger;
    }

    public void load(FileConfiguration config) {
        kits.clear();
        defaultKitId = config.getString("default-kit", "fighter");

        ConfigurationSection kitsSection = config.getConfigurationSection("kits");
        if (kitsSection == null) {
            logger.severe("Missing 'kits' section in config.yml.");
            return;
        }

        for (String kitId : kitsSection.getKeys(false)) {
            ConfigurationSection kitSection = kitsSection.getConfigurationSection(kitId);
            if (kitSection == null) continue;

            String displayName = kitSection.getString("display-name", kitId);

            List<ItemStack> items = new ArrayList<>();
            for (Map<?, ?> raw : kitSection.getMapList("items")) {
                ItemStack item = ItemBuilder.fromMap(raw, logger);
                if (item == null) continue;
                item.setAmount(ItemBuilder.intOrDefault(raw.get("amount"), 1));
                items.add(item);
            }

            List<PotionEffect> effects = new ArrayList<>();
            for (Map<?, ?> raw : kitSection.getMapList("effects")) {
                Object typeObj = raw.get("type");
                if (typeObj == null) continue;
                PotionEffectType type = Registry.POTION_EFFECT_TYPE.get(NamespacedKey.minecraft(String.valueOf(typeObj).toLowerCase()));
                if (type == null) {
                    logger.warning("Unknown potion effect type '" + typeObj + "' in kit '" + kitId + "'.");
                    continue;
                }
                int durationSeconds = ItemBuilder.intOrDefault(raw.get("duration-seconds"), 30);
                int amplifier = ItemBuilder.intOrDefault(raw.get("amplifier"), 0);
                effects.add(new PotionEffect(type, durationSeconds * 20, amplifier));
            }

            kits.put(kitId, new Kit(kitId, displayName, items, effects));
        }

        if (!kits.containsKey(defaultKitId) && !kits.isEmpty()) {
            defaultKitId = kits.keySet().iterator().next();
        }
    }

    public Kit getKit(String id) {
        return kits.get(id);
    }

    public Kit getDefaultKit() {
        return kits.get(defaultKitId);
    }

    public Collection<Kit> getKits() {
        return kits.values();
    }

    public boolean setPlayerKit(UUID uuid, String kitId) {
        if (!kits.containsKey(kitId)) return false;
        selections.put(uuid, kitId);
        return true;
    }

    public Kit getSelectedKit(UUID uuid) {
        String id = selections.get(uuid);
        return id != null && kits.containsKey(id) ? kits.get(id) : getDefaultKit();
    }

    public void clearSelections() {
        selections.clear();
    }
}
```

- [ ] **Step 3: Verify it compiles**

Run: `mvn -q package`
Expected: `BUILD SUCCESS`.

- [ ] **Step 4: Commit**

```bash
git add src/main/java/net/lasse/survivalgames/kit/
git commit -m "Add Kit model and config-driven KitManager"
```

---

### Task 6: Loot system (LootItem, LootTable, ChestRefillService)

**Files:**
- Create: `src/main/java/net/lasse/survivalgames/loot/LootItem.java`
- Create: `src/main/java/net/lasse/survivalgames/loot/LootTable.java`
- Create: `src/main/java/net/lasse/survivalgames/loot/ChestRefillService.java`

**Interfaces:**
- Consumes: `ItemBuilder.fromMap`/`intOrDefault` from Task 2.
- Produces: `LootItem` — constructor `LootItem(ItemStack template, int minAmount, int maxAmount)`; `roll(Random)` returns a cloned `ItemStack` with a random amount in `[minAmount, maxAmount]`.
- Produces: `LootTable` — constructor `LootTable(List<LootItem> commonItems, List<LootItem> rareItems, double commonChance, int minRollsPerChest, int maxRollsPerChest)`; static `LootTable.loadFromConfig(FileConfiguration, Logger)`; `rollChestContents(Random)` returns `List<ItemStack>`.
- Produces: `ChestRefillService` — constructor `ChestRefillService(LootTable)`; `setLootTable(LootTable)`; `refillChestsInRegion(World, Location center, double radius)` returns chest count refilled; `clearChestsInRegion(World, Location center, double radius)`.

- [ ] **Step 1: Create `src/main/java/net/lasse/survivalgames/loot/LootItem.java`**

```java
package net.lasse.survivalgames.loot;

import org.bukkit.inventory.ItemStack;

import java.util.Random;

public class LootItem {

    private final ItemStack template;
    private final int minAmount;
    private final int maxAmount;

    public LootItem(ItemStack template, int minAmount, int maxAmount) {
        this.template = template;
        this.minAmount = minAmount;
        this.maxAmount = maxAmount;
    }

    public ItemStack roll(Random random) {
        ItemStack result = template.clone();
        int span = Math.max(1, maxAmount - minAmount + 1);
        int amount = minAmount == maxAmount ? minAmount : minAmount + random.nextInt(span);
        result.setAmount(Math.max(1, amount));
        return result;
    }
}
```

- [ ] **Step 2: Create `src/main/java/net/lasse/survivalgames/loot/LootTable.java`**

```java
package net.lasse.survivalgames.loot;

import net.lasse.survivalgames.util.ItemBuilder;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.logging.Logger;

public class LootTable {

    private final List<LootItem> commonItems;
    private final List<LootItem> rareItems;
    private final double commonChance;
    private final int minRollsPerChest;
    private final int maxRollsPerChest;

    public LootTable(List<LootItem> commonItems, List<LootItem> rareItems,
                      double commonChance, int minRollsPerChest, int maxRollsPerChest) {
        this.commonItems = commonItems;
        this.rareItems = rareItems;
        this.commonChance = commonChance;
        this.minRollsPerChest = minRollsPerChest;
        this.maxRollsPerChest = maxRollsPerChest;
    }

    public static LootTable loadFromConfig(FileConfiguration config, Logger logger) {
        ConfigurationSection lootSection = config.getConfigurationSection("loot");
        if (lootSection == null) {
            logger.severe("Missing 'loot' section in config.yml.");
            return new LootTable(new ArrayList<>(), new ArrayList<>(), 0.7, 3, 6);
        }

        double commonChance = lootSection.getDouble("common-chance", 0.7);
        int minRolls = lootSection.getInt("rolls-per-chest.min", 3);
        int maxRolls = lootSection.getInt("rolls-per-chest.max", 6);

        List<LootItem> commonItems = loadItemList(lootSection.getMapList("common-items"), logger);
        List<LootItem> rareItems = loadItemList(lootSection.getMapList("rare-items"), logger);

        return new LootTable(commonItems, rareItems, commonChance, minRolls, maxRolls);
    }

    private static List<LootItem> loadItemList(List<Map<?, ?>> rawList, Logger logger) {
        List<LootItem> result = new ArrayList<>();
        for (Map<?, ?> raw : rawList) {
            ItemStack template = ItemBuilder.fromMap(raw, logger);
            if (template == null) continue;

            int min = 1, max = 1;
            Object amountObj = raw.get("amount");
            if (amountObj instanceof Map<?, ?> amountMap) {
                min = ItemBuilder.intOrDefault(amountMap.get("min"), 1);
                max = ItemBuilder.intOrDefault(amountMap.get("max"), min);
            }
            result.add(new LootItem(template, min, max));
        }
        return result;
    }

    // Each chest independently rolls N items (N in [minRollsPerChest, maxRollsPerChest]);
    // each roll independently picks the common or rare pool by commonChance, then a random
    // item from that pool. This is intentionally simple (no duplicate-prevention, no
    // guaranteed-rare-per-chest) to match a classic SG "open several chests to gear up" feel.
    public List<ItemStack> rollChestContents(Random random) {
        List<ItemStack> result = new ArrayList<>();
        if (commonItems.isEmpty() && rareItems.isEmpty()) return result;

        int span = Math.max(1, maxRollsPerChest - minRollsPerChest + 1);
        int rolls = minRollsPerChest == maxRollsPerChest ? minRollsPerChest : minRollsPerChest + random.nextInt(span);

        for (int i = 0; i < rolls; i++) {
            boolean useCommon = random.nextDouble() < commonChance;
            List<LootItem> pool = useCommon && !commonItems.isEmpty() ? commonItems
                    : !rareItems.isEmpty() ? rareItems : commonItems;
            if (pool.isEmpty()) continue;
            LootItem picked = pool.get(random.nextInt(pool.size()));
            result.add(picked.roll(random));
        }
        return result;
    }
}
```

- [ ] **Step 3: Create `src/main/java/net/lasse/survivalgames/loot/ChestRefillService.java`**

```java
package net.lasse.survivalgames.loot;

import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class ChestRefillService {

    private final Random random = new Random();
    private LootTable lootTable;

    public ChestRefillService(LootTable lootTable) {
        this.lootTable = lootTable;
    }

    public void setLootTable(LootTable lootTable) {
        this.lootTable = lootTable;
    }

    public int refillChestsInRegion(World world, Location center, double radius) {
        int count = 0;
        for (BlockState state : findChestsInRegion(world, center, radius)) {
            Chest chest = (Chest) state;
            chest.getBlockInventory().clear();
            for (ItemStack item : lootTable.rollChestContents(random)) {
                chest.getBlockInventory().addItem(item);
            }
            count++;
        }
        return count;
    }

    public void clearChestsInRegion(World world, Location center, double radius) {
        for (BlockState state : findChestsInRegion(world, center, radius)) {
            ((Chest) state).getBlockInventory().clear();
        }
    }

    // Scans by chunk (not by raw block coordinate) and reads each chunk's tile-entity list,
    // since walking every block in a 300x300 cuboid across full world height would be far
    // more expensive than the handful of chunk lookups this needs. Chests are expected to
    // already be placed by the map builder; this never creates or destroys chest blocks.
    private List<BlockState> findChestsInRegion(World world, Location center, double radius) {
        List<BlockState> chests = new ArrayList<>();
        int minChunkX = (int) Math.floor(center.getX() - radius) >> 4;
        int maxChunkX = (int) Math.floor(center.getX() + radius) >> 4;
        int minChunkZ = (int) Math.floor(center.getZ() - radius) >> 4;
        int maxChunkZ = (int) Math.floor(center.getZ() + radius) >> 4;

        double minX = center.getX() - radius, maxX = center.getX() + radius;
        double minZ = center.getZ() - radius, maxZ = center.getZ() + radius;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                Chunk chunk = world.getChunkAt(cx, cz);
                for (BlockState state : chunk.getTileEntities()) {
                    if (state instanceof Chest) {
                        double x = state.getX(), z = state.getZ();
                        if (x >= minX && x <= maxX && z >= minZ && z <= maxZ) {
                            chests.add(state);
                        }
                    }
                }
            }
        }
        return chests;
    }
}
```

- [ ] **Step 4: Verify it compiles**

Run: `mvn -q package`
Expected: `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/net/lasse/survivalgames/loot/
git commit -m "Add LootTable roll logic and chunk-scanning ChestRefillService"
```

---

### Task 7: BorderController

**Files:**
- Create: `src/main/java/net/lasse/survivalgames/game/BorderController.java`

**Interfaces:**
- Consumes: `Arena` from Task 3 (`getWorld()`, `getBorderCenter()`, `getBorderSizeStart()`).
- Produces: `BorderController` — constructor `BorderController(Arena)`; `resetToStart()` (recenters + snaps border to `borderSizeStart` instantly); `beginShrink(double targetSize, long durationSeconds)` (wraps `WorldBorder#setSize(double, long)` — Bukkit/Paper's native border animates the shrink itself, so this plugin never has to interpolate size by hand); `getCurrentSize()`; `hasReachedMinimum(double minSize)`.

- [ ] **Step 1: Create `src/main/java/net/lasse/survivalgames/game/BorderController.java`**

```java
package net.lasse.survivalgames.game;

import org.bukkit.WorldBorder;

public class BorderController {

    private final Arena arena;

    public BorderController(Arena arena) {
        this.arena = arena;
    }

    private WorldBorder border() {
        return arena.getWorld().getWorldBorder();
    }

    public void resetToStart() {
        WorldBorder wb = border();
        wb.setCenter(arena.getBorderCenter());
        wb.setSize(arena.getBorderSizeStart());
    }

    // The native WorldBorder API animates the client-side shrink and applies border damage
    // itself once players are outside it — this plugin only has to state the target size and
    // duration once, not tick-by-tick recompute an intermediate size.
    public void beginShrink(double targetSize, long durationSeconds) {
        border().setSize(targetSize, durationSeconds);
    }

    public double getCurrentSize() {
        return border().getSize();
    }

    public boolean hasReachedMinimum(double minSize) {
        return getCurrentSize() <= minSize + 0.5;
    }
}
```

- [ ] **Step 2: Verify it compiles**

Run: `mvn -q package`
Expected: `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add src/main/java/net/lasse/survivalgames/game/BorderController.java
git commit -m "Add BorderController wrapping native WorldBorder shrink"
```

---

### Task 8: GameManager state machine

**Files:**
- Create: `src/main/java/net/lasse/survivalgames/game/GameManager.java`

**Interfaces:**
- Consumes: `Arena`, `GamePhase`, `BorderController` (Tasks 3, 7); `KitManager`/`Kit` (Task 5); `ChestRefillService` (Task 6); `StatsManager` (Task 4); `Messages` (Task 2).
- Produces (used by later tasks — listeners in Task 10, command in Task 11, main class in Task 12):
  - `GameManager(Plugin, KitManager, ChestRefillService, StatsManager, Arena)`
  - `loadTimings(FileConfiguration config)`
  - `updateArena(Arena arena)`, `isArenaValid()`, `getArena()`
  - `start()`, `stop()`
  - `getPhase()` → `GamePhase`
  - `addPlayer(Player)` → `boolean`, `removePlayer(Player)` → `boolean`
  - `isParticipant(UUID)`, `isAlive(UUID)`, `isEliminated(UUID)` → `boolean`
  - `getAlivePlayers()` → `Set<UUID>`, `getWaitingPlayers()` → `Set<UUID>`
  - `isCombatPhase()` → `boolean` (true during `ACTIVE`/`BORDER_SHRINK`/`DEATHMATCH` — gates PvP and environmental damage)
  - `isMatchInProgress()` → `boolean` (true during `GRACE` plus all combat phases — gates block break/place)
  - `getSecondsRemainingInPhase()` → `int`
  - `forceStart()` → `boolean`, `forceStop()`
  - `handleDeath(Player victim, Player killer)`, `handleDisconnect(UUID uuid)`
  - `getKillsThisMatch(UUID)` → `int` (per-match kill count, separate from `StatsManager`'s all-time total; used by the scoreboard)

- [ ] **Step 1: Create `src/main/java/net/lasse/survivalgames/game/GameManager.java`**

```java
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
```

- [ ] **Step 2: Verify it compiles**

Run: `mvn -q package`
Expected: `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add src/main/java/net/lasse/survivalgames/game/GameManager.java
git commit -m "Add GameManager 8-phase match state machine"
```

---

### Task 9: ScoreboardManager

**Files:**
- Create: `src/main/java/net/lasse/survivalgames/scoreboard/ScoreboardManager.java`

**Interfaces:**
- Consumes: `GameManager.getPhase()`, `getAlivePlayers()`, `getSecondsRemainingInPhase()`, `getKillsThisMatch(UUID)` (Task 8).
- Produces: `ScoreboardManager` — constructor `ScoreboardManager(Plugin, GameManager)`; `start()`/`stop()` (runs its own 1-second repeating task independent of `GameManager`'s tick, avoiding a constructor-order circular dependency between the two classes); `updateAll()`; `updateFor(Player)`; `removeFor(Player)`.

- [ ] **Step 1: Create `src/main/java/net/lasse/survivalgames/scoreboard/ScoreboardManager.java`**

```java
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
```

- [ ] **Step 2: Verify it compiles**

Run: `mvn -q package`
Expected: `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add src/main/java/net/lasse/survivalgames/scoreboard/
git commit -m "Add ScoreboardManager live sidebar"
```

---

### Task 10: Listeners

**Files:**
- Create: `src/main/java/net/lasse/survivalgames/listeners/PlayerDeathListener.java`
- Create: `src/main/java/net/lasse/survivalgames/listeners/PlayerRespawnListener.java`
- Create: `src/main/java/net/lasse/survivalgames/listeners/PlayerDamageListener.java`
- Create: `src/main/java/net/lasse/survivalgames/listeners/BlockProtectionListener.java`
- Create: `src/main/java/net/lasse/survivalgames/listeners/PlayerJoinQuitListener.java`

**Interfaces:**
- Consumes: `GameManager` methods from Task 8 (`isParticipant`, `handleDeath`, `handleDisconnect`, `isEliminated`, `isArenaValid`, `getArena`, `isCombatPhase`, `isAlive`, `isMatchInProgress`); `StatsManager.updateName` (Task 4); `ScoreboardManager.updateFor` (Task 9).
- Produces: five `Listener` implementations, registered by the main plugin class in Task 12. No other class depends on these directly.

Design notes carried over from the approved spec: eliminated players become spectators of the *arena* (not sent to the lobby) until the match resets, so they can keep watching; all damage is cancelled for non-participants and for participants outside the combat phases (`ACTIVE`/`BORDER_SHRINK`/`DEATHMATCH`), covering both PvP and environmental hazards (fall, lava, drowning) uniformly; block break/place is allowed for alive participants from `GRACE` onward (players need to be able to dig into structures to reach chests) but blocked everywhere else.

- [ ] **Step 1: Create `src/main/java/net/lasse/survivalgames/listeners/PlayerDeathListener.java`**

```java
package net.lasse.survivalgames.listeners;

import net.lasse.survivalgames.game.GameManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

public class PlayerDeathListener implements Listener {

    private final GameManager gameManager;

    public PlayerDeathListener(GameManager gameManager) {
        this.gameManager = gameManager;
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        if (!gameManager.isParticipant(victim.getUniqueId())) return;
        gameManager.handleDeath(victim, victim.getKiller());
    }
}
```

- [ ] **Step 2: Create `src/main/java/net/lasse/survivalgames/listeners/PlayerRespawnListener.java`**

```java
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
```

- [ ] **Step 3: Create `src/main/java/net/lasse/survivalgames/listeners/PlayerDamageListener.java`**

```java
package net.lasse.survivalgames.listeners;

import net.lasse.survivalgames.game.GameManager;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;

public class PlayerDamageListener implements Listener {

    private final GameManager gameManager;

    public PlayerDamageListener(GameManager gameManager) {
        this.gameManager = gameManager;
    }

    @EventHandler
    public void onEntityDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;

        if (!gameManager.isParticipant(victim.getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        // Damage (PvP and environmental alike) only counts during the three combat phases;
        // WAITING/COUNTDOWN/GRACE/ENDING/RESETTING are all no-damage so nobody dies before
        // or after the part of the match that's supposed to count.
        if (!gameManager.isCombatPhase()) {
            event.setCancelled(true);
            return;
        }

        if (event instanceof EntityDamageByEntityEvent byEntity) {
            Entity damager = byEntity.getDamager();
            if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
                damager = shooter;
            }
            if (damager instanceof Player attacker && !gameManager.isAlive(attacker.getUniqueId())) {
                event.setCancelled(true);
            }
        }
    }
}
```

- [ ] **Step 4: Create `src/main/java/net/lasse/survivalgames/listeners/BlockProtectionListener.java`**

```java
package net.lasse.survivalgames.listeners;

import net.lasse.survivalgames.game.GameManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;

public class BlockProtectionListener implements Listener {

    private final GameManager gameManager;

    public BlockProtectionListener(GameManager gameManager) {
        this.gameManager = gameManager;
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (!isAllowed(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!isAllowed(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    private boolean isAllowed(Player player) {
        return gameManager.isMatchInProgress() && gameManager.isAlive(player.getUniqueId());
    }
}
```

- [ ] **Step 5: Create `src/main/java/net/lasse/survivalgames/listeners/PlayerJoinQuitListener.java`**

```java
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
```

- [ ] **Step 6: Verify it compiles**

Run: `mvn -q package`
Expected: `BUILD SUCCESS`.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/net/lasse/survivalgames/listeners/
git commit -m "Add death/respawn/damage/block/join-quit listeners"
```

---

### Task 11: SgCommand

**Files:**
- Create: `src/main/java/net/lasse/survivalgames/commands/SgCommand.java`

**Interfaces:**
- Consumes: `GameManager` (`addPlayer`, `removePlayer`, `forceStart`, `forceStop`, `isArenaValid`, `getArena`, `getPhase`) from Task 8; `Arena.addSpawnPoint`/`setBorderCenter`/`getSpawnPoints` from Task 3; `KitManager.getKits`/`setPlayerKit` from Task 5; `StatsManager.getTopByKills`/`getTopByWins` from Task 4; `Messages.send` from Task 2. Also consumes `SurvivalGamesPlugin.reloadConfigAndManagers()`, a method Task 12 adds — see Step 2 below, the project won't compile until then.
- Produces: `SgCommand implements CommandExecutor, TabCompleter` — constructor `SgCommand(SurvivalGamesPlugin, GameManager, KitManager, StatsManager)`. Registered as both executor and tab-completer for the `sg` command by `SurvivalGamesPlugin` in Task 12.

- [ ] **Step 1: Create `src/main/java/net/lasse/survivalgames/commands/SgCommand.java`**

```java
package net.lasse.survivalgames.commands;

import net.lasse.survivalgames.SurvivalGamesPlugin;
import net.lasse.survivalgames.game.Arena;
import net.lasse.survivalgames.game.GameManager;
import net.lasse.survivalgames.game.GamePhase;
import net.lasse.survivalgames.kit.Kit;
import net.lasse.survivalgames.kit.KitManager;
import net.lasse.survivalgames.stats.PlayerStats;
import net.lasse.survivalgames.stats.StatsManager;
import net.lasse.survivalgames.util.Messages;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class SgCommand implements CommandExecutor, TabCompleter {

    private final SurvivalGamesPlugin plugin;
    private final GameManager gameManager;
    private final KitManager kitManager;
    private final StatsManager statsManager;

    public SgCommand(SurvivalGamesPlugin plugin, GameManager gameManager, KitManager kitManager, StatsManager statsManager) {
        this.plugin = plugin;
        this.gameManager = gameManager;
        this.kitManager = kitManager;
        this.statsManager = statsManager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            Messages.send(sender, "Usage: /sg <join|leave|kit|leaderboard|start|stop|setspawn|setborder|reload>");
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "join" -> handleJoin(sender);
            case "leave" -> handleLeave(sender);
            case "kit" -> handleKit(sender, args);
            case "leaderboard" -> handleLeaderboard(sender, args);
            case "start" -> handleStart(sender);
            case "stop" -> handleStop(sender);
            case "setspawn" -> handleSetSpawn(sender);
            case "setborder" -> handleSetBorder(sender);
            case "reload" -> handleReload(sender);
            default -> Messages.send(sender, "Unknown subcommand.");
        }
        return true;
    }

    private void handleJoin(CommandSender sender) {
        if (!(sender instanceof Player player)) { Messages.send(sender, "Players only."); return; }
        if (gameManager.addPlayer(player)) {
            Messages.send(player, "You joined the Survival Games lobby.");
        } else {
            Messages.send(player, "Could not join (game full or already in progress).");
        }
    }

    private void handleLeave(CommandSender sender) {
        if (!(sender instanceof Player player)) { Messages.send(sender, "Players only."); return; }
        if (gameManager.removePlayer(player)) {
            Messages.send(player, "You left the Survival Games lobby.");
        } else {
            Messages.send(player, "You are not in the lobby.");
        }
    }

    private void handleKit(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) { Messages.send(sender, "Players only."); return; }
        if (args.length < 2) {
            String names = kitManager.getKits().stream().map(Kit::getId).collect(Collectors.joining(", "));
            Messages.send(player, "Available kits: " + names);
            return;
        }
        if (kitManager.setPlayerKit(player.getUniqueId(), args[1].toLowerCase())) {
            Messages.send(player, "Kit set to " + args[1].toLowerCase() + ".");
        } else {
            Messages.send(player, "Unknown kit: " + args[1]);
        }
    }

    private void handleLeaderboard(CommandSender sender, String[] args) {
        String type = args.length >= 2 ? args[1].toLowerCase() : "kills";
        List<PlayerStats> top = type.equals("wins") ? statsManager.getTopByWins(10) : statsManager.getTopByKills(10);
        Messages.send(sender, "Top players by " + type + ":");
        int rank = 1;
        for (PlayerStats stats : top) {
            int value = type.equals("wins") ? stats.getWins() : stats.getKills();
            Messages.send(sender, rank + ". " + stats.getName() + " - " + value);
            rank++;
        }
    }

    private void handleStart(CommandSender sender) {
        if (!sender.hasPermission("survivalgames.admin")) { Messages.send(sender, "No permission."); return; }
        if (gameManager.forceStart()) {
            Messages.send(sender, "Match started.");
        } else {
            Messages.send(sender, "Could not start (no players in lobby, arena invalid, or match already running).");
        }
    }

    private void handleStop(CommandSender sender) {
        if (!sender.hasPermission("survivalgames.admin")) { Messages.send(sender, "No permission."); return; }
        gameManager.forceStop();
        Messages.send(sender, "Match stopped.");
    }

    private void handleSetSpawn(CommandSender sender) {
        if (!sender.hasPermission("survivalgames.admin")) { Messages.send(sender, "No permission."); return; }
        if (!(sender instanceof Player player)) { Messages.send(sender, "Players only."); return; }
        if (!gameManager.isArenaValid()) { Messages.send(sender, "Arena not configured; set 'arena.world' first."); return; }

        Arena arena = gameManager.getArena();
        arena.addSpawnPoint(player.getLocation());

        List<Map<String, Object>> spawnList = new ArrayList<>();
        for (Location loc : arena.getSpawnPoints()) {
            Map<String, Object> map = new HashMap<>();
            map.put("x", loc.getX());
            map.put("y", loc.getY());
            map.put("z", loc.getZ());
            spawnList.add(map);
        }
        plugin.getConfig().set("arena.spawn-points", spawnList);
        plugin.saveConfig();
        Messages.send(sender, "Added spawn point #" + arena.getSpawnPoints().size());
    }

    private void handleSetBorder(CommandSender sender) {
        if (!sender.hasPermission("survivalgames.admin")) { Messages.send(sender, "No permission."); return; }
        if (!(sender instanceof Player player)) { Messages.send(sender, "Players only."); return; }
        if (!gameManager.isArenaValid()) { Messages.send(sender, "Arena not configured; set 'arena.world' first."); return; }

        Arena arena = gameManager.getArena();
        Location loc = player.getLocation();
        arena.setBorderCenter(loc);
        plugin.getConfig().set("arena.border-center.x", loc.getX());
        plugin.getConfig().set("arena.border-center.y", loc.getY());
        plugin.getConfig().set("arena.border-center.z", loc.getZ());
        plugin.saveConfig();
        Messages.send(sender, "Border center updated to your location.");
    }

    private void handleReload(CommandSender sender) {
        if (!sender.hasPermission("survivalgames.admin")) { Messages.send(sender, "No permission."); return; }
        if (gameManager.getPhase() != GamePhase.WAITING) {
            Messages.send(sender, "Cannot reload while a match is in progress.");
            return;
        }
        plugin.reloadConfigAndManagers();
        Messages.send(sender, "Configuration reloaded.");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("join", "leave", "kit", "leaderboard", "start", "stop", "setspawn", "setborder", "reload")
                    .stream().filter(s -> s.startsWith(args[0].toLowerCase())).collect(Collectors.toList());
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("kit")) {
            return kitManager.getKits().stream().map(Kit::getId)
                    .filter(s -> s.startsWith(args[1].toLowerCase())).collect(Collectors.toList());
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("leaderboard")) {
            return List.of("kills", "wins").stream()
                    .filter(s -> s.startsWith(args[1].toLowerCase())).collect(Collectors.toList());
        }
        return new ArrayList<>();
    }
}
```

- [ ] **Step 2: Do not run `mvn package` yet**

This class calls `plugin.reloadConfigAndManagers()`, a method Task 12 adds to
`SurvivalGamesPlugin`. The project will not compile until Task 12 is done — that's expected,
not a bug in this task. Skip the compile-verify step here; Task 12's own verify step is the
first point the whole project must build clean.

- [ ] **Step 3: Commit**

```bash
git add src/main/java/net/lasse/survivalgames/commands/
git commit -m "Add SgCommand executor and tab-completer"
```

---

### Task 12: Final wiring in SurvivalGamesPlugin

**Files:**
- Modify: `src/main/java/net/lasse/survivalgames/SurvivalGamesPlugin.java` (full rewrite of `onEnable`/`onDisable`, plus a new `reloadConfigAndManagers()` method)

**Interfaces:**
- Consumes every class produced by Tasks 2–11.
- Produces: `SurvivalGamesPlugin.reloadConfigAndManagers()` — re-reads `config.yml`, rebuilds `KitManager`, `LootTable`/`ChestRefillService`, and `Arena`, then pushes the new `Arena` and timings into the existing `GameManager` via `updateArena`/`loadTimings`. Only ever called from `SgCommand.handleReload`, which already guards that the game is in `WAITING`.

This is the task where the `SgCommand` compile failure from Task 11 gets resolved, because `SurvivalGamesPlugin` now has the method it forward-referenced.

- [ ] **Step 1: Rewrite `src/main/java/net/lasse/survivalgames/SurvivalGamesPlugin.java`**

```java
package net.lasse.survivalgames;

import net.lasse.survivalgames.commands.SgCommand;
import net.lasse.survivalgames.game.Arena;
import net.lasse.survivalgames.game.GameManager;
import net.lasse.survivalgames.kit.KitManager;
import net.lasse.survivalgames.listeners.BlockProtectionListener;
import net.lasse.survivalgames.listeners.PlayerDamageListener;
import net.lasse.survivalgames.listeners.PlayerDeathListener;
import net.lasse.survivalgames.listeners.PlayerJoinQuitListener;
import net.lasse.survivalgames.listeners.PlayerRespawnListener;
import net.lasse.survivalgames.loot.ChestRefillService;
import net.lasse.survivalgames.loot.LootTable;
import net.lasse.survivalgames.scoreboard.ScoreboardManager;
import net.lasse.survivalgames.stats.StatsManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

public class SurvivalGamesPlugin extends JavaPlugin {

    private StatsManager statsManager;
    private KitManager kitManager;
    private LootTable lootTable;
    private ChestRefillService chestRefillService;
    private GameManager gameManager;
    private ScoreboardManager scoreboardManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        statsManager = new StatsManager(this, new File(getDataFolder(), "playerstats.yml"));
        statsManager.load();
        statsManager.startAutosave(20L * 60L * getConfig().getInt("autosave-minutes", 5));

        kitManager = new KitManager(getLogger());
        kitManager.load(getConfig());

        lootTable = LootTable.loadFromConfig(getConfig(), getLogger());
        chestRefillService = new ChestRefillService(lootTable);

        Arena arena = Arena.loadFromConfig(getConfig(), getLogger());
        if (arena == null) {
            getLogger().severe("Arena configuration is invalid. Fix config.yml and run /sg reload before starting a match.");
        }

        gameManager = new GameManager(this, kitManager, chestRefillService, statsManager, arena);
        gameManager.loadTimings(getConfig());
        gameManager.start();

        scoreboardManager = new ScoreboardManager(this, gameManager);
        scoreboardManager.start();

        getServer().getPluginManager().registerEvents(new PlayerDeathListener(gameManager), this);
        getServer().getPluginManager().registerEvents(new PlayerRespawnListener(gameManager), this);
        getServer().getPluginManager().registerEvents(new PlayerDamageListener(gameManager), this);
        getServer().getPluginManager().registerEvents(new BlockProtectionListener(gameManager), this);
        getServer().getPluginManager().registerEvents(new PlayerJoinQuitListener(gameManager, statsManager, scoreboardManager), this);

        SgCommand sgCommand = new SgCommand(this, gameManager, kitManager, statsManager);
        getCommand("sg").setExecutor(sgCommand);
        getCommand("sg").setTabCompleter(sgCommand);

        getLogger().info("SurvivalGames enabled.");
    }

    @Override
    public void onDisable() {
        if (gameManager != null) gameManager.stop();
        if (scoreboardManager != null) scoreboardManager.stop();
        if (statsManager != null) statsManager.save();
        getLogger().info("SurvivalGames disabled.");
    }

    public void reloadConfigAndManagers() {
        reloadConfig();
        kitManager.load(getConfig());
        lootTable = LootTable.loadFromConfig(getConfig(), getLogger());
        chestRefillService.setLootTable(lootTable);
        Arena arena = Arena.loadFromConfig(getConfig(), getLogger());
        if (arena == null) {
            getLogger().severe("Arena configuration is invalid after reload; the previous arena (if any) is kept.");
        } else {
            gameManager.updateArena(arena);
        }
        gameManager.loadTimings(getConfig());
    }
}
```

Note the `reloadConfigAndManagers` fix vs. the earlier draft: an invalid arena on reload keeps the *previous* valid `Arena` rather than nulling it out from under an otherwise-working setup — a config typo shouldn't disable a server that was already running fine.

- [ ] **Step 2: Verify the full project compiles and packages**

Run: `mvn -q package`
Expected: `BUILD SUCCESS`, `target/survivalgames-1.0.0.jar` exists. This is the first point where the whole project (including `SgCommand` from Task 11) must compile clean.

- [ ] **Step 3: Commit**

```bash
git add src/main/java/net/lasse/survivalgames/SurvivalGamesPlugin.java
git commit -m "Wire up all managers, listeners, and commands in SurvivalGamesPlugin"
```

---

### Task 13: README + manual end-to-end test checklist

**Files:**
- Create: `README.md`
- Create: `TESTING.md`

**Interfaces:** None — this task produces documentation, not code. It is the acceptance test for the whole plan: per the approved spec, no unit-test framework was added, so this manual checklist run on a real Purpur 1.21.x server is what actually verifies the plugin against the original acceptance criteria (full game cycle, loot refill, kit selection, stat persistence across a restart, `/sg leaderboard` accuracy, config editability).

- [ ] **Step 1: Create `README.md`**

```markdown
# SurvivalGames

A GommeHD-style Survival Games minigame plugin for Paper/Purpur 1.21.x.

## Build

    mvn package

Produces `target/survivalgames-1.0.0.jar`.

## Install

1. Drop the jar into your server's `plugins/` folder and start the server once to generate
   `plugins/SurvivalGames/config.yml`.
2. Build (or designate) an arena world with a chest-filled map. Empty chests placed anywhere
   in the map are auto-detected and filled at match start — no chest coordinates needed in config.
3. Edit `plugins/SurvivalGames/config.yml`:
   - `arena.world` — the world name
   - `arena.border-center` / `arena.lobby-location` — coordinates
   - `arena.spawn-points` — one entry per player slot (the plugin cycles through the list if
     there are more players than spawn points); `/sg setspawn` (admin, in-game) appends your
     current location instead of hand-editing YAML
   - `arena.border-size-start` / `arena.border-size-min`
   - `min-players` / `max-players`, timing fields, `kits.*`, `loot.*`
4. Run `/sg reload` (only works while the game is in the `WAITING` phase) to apply config
   changes without restarting the server.

## Commands

- `/sg join` / `/sg leave` — join or leave the waiting lobby
- `/sg kit <id>` — pick a kit (run with no argument to list available kits)
- `/sg leaderboard [kills|wins]` — top 10 players (defaults to kills)
- `/sg start` / `/sg stop` — admin: force-start or force-stop the match
- `/sg setspawn` — admin: add your current location as a spawn point
- `/sg setborder` — admin: set the border center to your current location
- `/sg reload` — admin: reload `config.yml` (only while `WAITING`)

## Permissions

- `survivalgames.admin` (default: `op`) — start/stop/setspawn/setborder/reload

## Stats storage

Per-player kills/wins/games-played persist in `plugins/SurvivalGames/playerstats.yml`,
keyed by player UUID. Saved on every stat change plus every `autosave-minutes` and on
plugin disable.
```

- [ ] **Step 2: Create `TESTING.md`**

```markdown
# Manual End-to-End Test Checklist

No automated test suite is included (see the design spec's reasoning: Bukkit's game loop
needs a live server to exercise meaningfully, and mocking it is more infrastructure than
this plugin's scope warrants). Run this checklist on a real Purpur 1.21.x test server
after `mvn package` to verify the plugin against the original acceptance criteria.

Setup: at least 2, ideally 4+, test accounts (alts or a small friend group) so `min-players`
can be reached without editing config down to 1.

## 1. Build and load

- [ ] `mvn package` succeeds, `target/survivalgames-1.0.0.jar` exists.
- [ ] Jar loads on a Purpur 1.21.x server with no console errors on startup.
- [ ] `plugins/SurvivalGames/config.yml` is generated on first run.

## 2. Arena setup

- [ ] Edit `config.yml` arena section (or use `/sg setspawn` × several + `/sg setborder`)
      to point at a real world with chests placed in it.
- [ ] `/sg reload` while no match is running applies the changes with no console errors.

## 3. Full game cycle

- [ ] `/sg join` from each test account adds them to the lobby (confirm via scoreboard
      "Alive"/chat message — lobby count, not alive count, before the match starts).
- [ ] Once `min-players` is reached, `COUNTDOWN` starts automatically; countdown messages
      appear at the expected seconds-remaining marks.
- [ ] At countdown end: all players teleport to distinct spawn points, receive their
      selected (or default) kit's items/armor/effects, and `GRACE` begins.
- [ ] During `GRACE`, hitting another player deals no damage; taking fall/lava damage also
      does nothing.
- [ ] After `grace-seconds`, `ACTIVE` begins — PvP and environmental damage now apply.
- [ ] After `border-shrink-start-seconds`, `BORDER_SHRINK` begins — world border visibly
      shrinks toward `border-size-min` over `border-shrink-duration-seconds`; warning
      messages fire at the configured `border-warning-seconds` marks.
- [ ] Reducing alive players to `deathmatch-player-threshold` (or letting the border finish
      shrinking) triggers `DEATHMATCH` — survivors teleport to a ring around the border center.
- [ ] Killing all but one player ends the match: winner announced, `ENDING` phase holds for
      `ending-display-seconds`, then `RESETTING` returns everyone to the lobby location and
      the world border resets to `border-size-start`.
- [ ] After `reset-delay-seconds`, phase returns to `WAITING` and a new match can be started.

## 4. Loot chests

- [ ] Chests in the arena are empty before the match (or contain leftovers from a previous
      test) and are refilled with new random contents exactly once, at the `GRACE` transition.
- [ ] Refilled contents are a mix of common and rare items roughly matching the configured
      `loot.common-chance` (spot-check a handful of chests, not a statistical audit).
- [ ] Chests are cleared again at `RESETTING` (open one right after reset — should be empty).

## 5. Kits

- [ ] `/sg kit` with no argument lists all configured kit IDs.
- [ ] `/sg kit <id>` for each of the 5 default kits (fighter/archer/tank/assassin/support)
      correctly sets that selection.
- [ ] At match start, each player who picked a kit receives exactly that kit's items/armor;
      a player who never ran `/sg kit` receives `default-kit`'s items instead.
- [ ] The assassin kit's Invisibility effect and the support kit's splash healing potions
      are present and functional (drink/throw and confirm the effect applies).

## 6. Stats persistence

- [ ] Play a full match; confirm the winner's `wins` and every participant's `games-played`
      incremented, and each kill during the match incremented the killer's `kills`
      (`/sg leaderboard kills` and `/sg leaderboard wins` reflect it immediately).
- [ ] Stop the server (or just `/sg leaderboard` before and after) and restart it.
- [ ] `/sg leaderboard kills` and `/sg leaderboard wins` after restart show the same values
      as before — confirms `plugins/SurvivalGames/playerstats.yml` persisted correctly.

## 7. Leaderboard command

- [ ] `/sg leaderboard` (no argument) defaults to kills ranking.
- [ ] `/sg leaderboard wins` shows wins ranking.
- [ ] Rankings are correctly sorted descending and show player names, not UUIDs.

## 8. Config editability

- [ ] Changing `min-players`, `max-players`, any timing field, a kit's items, or the loot
      table in `config.yml`, then running `/sg reload`, changes behavior on the next match
      with no code changes or restart required.
```

- [ ] **Step 3: Commit**

```bash
git add README.md TESTING.md
git commit -m "Add README and manual end-to-end test checklist"
```

---
