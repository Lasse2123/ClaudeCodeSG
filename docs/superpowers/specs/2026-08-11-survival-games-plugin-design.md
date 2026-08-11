# Survival Games Plugin — Design Spec

Date: 2026-08-11
Status: Approved

## Objective

A standalone Paper/Purpur plugin (targeting Minecraft 1.21.x) that replicates the core
"Survival Games" experience: loot-based PvP arena game with shrinking border, kits,
persistent stats, and a leaderboard. Single fixed arena defined via config — no map voting.

## Build Tooling

Maven. The plugin only needs the Paper API as a `provided` dependency (resolved from the
PaperMC Maven repo); it does not touch NMS internals, so `paperweight-userdev`/Gradle is
unnecessary overhead. No dependencies beyond the Paper API.

## Storage

YAML flat file (`playerstats.yml` in the plugin's data folder) for persistent per-player
stats (kills, wins, gamesPlayed). Loaded into an in-memory `Map<UUID, PlayerStats>` on
enable.

Reasoning for YAML over SQLite: the dataset is a small flat per-player record set with no
relational structure, YAML is human-readable/editable by server admins, and SQLite would
require bundling `sqlite-jdbc` — an unnecessary dependency for this scale of data. Saves
happen on every stat change (kill/win/game-played), plus an async autosave every 5 minutes,
plus a final save on plugin disable — so a hard crash loses at most a few seconds of data.

## Project Structure (Maven)

```
survivalgames/
  pom.xml
  src/main/java/net/lasse/survivalgames/
    SurvivalGamesPlugin.java          (bootstrap: onEnable/onDisable, wiring)
    game/
      GameManager.java                (state machine, 1s tick loop)
      GamePhase.java                  (enum: WAITING, COUNTDOWN, GRACE, ACTIVE,
                                        BORDER_SHRINK, DEATHMATCH, ENDING, RESETTING)
      Arena.java                      (spawn points, border center/sizes, world)
      BorderController.java           (wraps WorldBorder shrink math/timing)
    kit/
      Kit.java
      KitManager.java                 (loads kits from config, applies to player)
      KitSelectionListener/Command    (chat command based selection, no GUI)
    loot/
      LootTable.java, LootTier.java
      ChestRefillService.java         (scans arena bounds for chests, fills from tiers)
    stats/
      PlayerStats.java
      StatsManager.java               (YAML load/save, in-memory cache, leaderboard sort)
    scoreboard/
      ScoreboardManager.java          (per-player sidebar, updated each tick)
    commands/
      SgCommand.java                  (/sg join,leave,kit,leaderboard,start,stop,
                                        setspawn,setborder,reload)
    listeners/
      PlayerDeathListener.java
      PlayerDamageListener.java       (block friendly-fire-adjacent edge cases, grace-period no-PvP)
      BlockProtectionListener.java    (block break/place protection in arena during match)
      PlayerJoinQuitListener.java
    util/
      ItemBuilder.java
      Messages.java
  src/main/resources/
    plugin.yml
    config.yml
```

## Game State Machine

`GameManager` runs one repeating Bukkit task (1-second tick) and holds a `GamePhase`.
Each phase has an entry hook, an exit hook, and a per-tick handler.

- **WAITING** — players join the lobby, pick kits via `/sg kit <name>`. Countdown arms
  once player count reaches `min-players`.
- **COUNTDOWN** (config seconds) — resets back to WAITING if players drop below
  `min-players` mid-countdown. At the end of countdown: teleport all players to arena
  spawn points, apply chosen (or default) kits, and refill loot chests — refill happens
  last so no one can loot before the match actually starts.
- **GRACE** (config seconds, e.g. 30s) — PvP disabled, border stays at `border-size-start`.
  Lets players loot and reposition safely.
- **ACTIVE** — PvP enabled, border still static, waiting for the configured
  `border-shrink-start` time to elapse.
- **BORDER_SHRINK** — `BorderController` calls `WorldBorder#setSize(target, durationSeconds)`
  exactly once on phase entry (native Bukkit API handles the actual shrink animation/damage);
  the tick loop only broadcasts time-remaining warnings at configured intervals. This phase
  carries the most in-code commentary since the shrink schedule (single continuous shrink
  from `border-size-start` to `border-size-min` over `border-shrink-duration`) is the
  trickiest tunable to get feeling right.
- **DEATHMATCH** — triggered when EITHER the border reaches `border-size-min` OR alive
  player count drops to `deathmatch-player-threshold`, whichever comes first. Survivors are
  teleported to positions on a tight ring around `border-center`, given a short renewed
  grace period, then PvP resumes with no further border shrink.
- **ENDING** — triggered when alive count reaches 1 (or 0, e.g. simultaneous deaths). Winner
  gets a win + game-played credit; all other participants get a game-played credit. Kill
  stats were already persisted live as deaths occurred.
- **RESETTING** — world border reset to `border-size-start`, chest contents cleared,
  players moved to the configured lobby location, short delay, then back to WAITING.

Deaths: `PlayerDeathEvent` credits the killer (if any) with a kill stat immediately
(persisted right away, not batched). The victim is switched to spectator mode (no
respawn into the arena) and removed from the alive-player count. Disconnects mid-match
are treated as a death-equivalent removal from the alive count (no kill credited).

## Loot Chests

Arena config holds only `world`, `spawn-points` (list of locations), `border-center`,
`border-size-start`, `border-size-min` — **no explicit chest coordinate list is required**.
At the end of COUNTDOWN, `ChestRefillService` scans a cuboid region centered on
`border-center` (radius = half of `border-size-start`) for existing `Chest` block entities
already placed by the map builder, clears their contents, and fills each with a randomly
rolled set of items drawn from the configured loot table. Roll count per chest and the
common/rare weighting are both config-driven.

Default loot ratio: **70% common / 30% rare** per item roll (classic SG feel — most
chests give basic gear, rare items like enchanted gear/golden apples/potions are a genuine
find). Fully editable in `config.yml`.

## Kits

Five kits ship by default, fully defined in `config.yml` (material + count lists, optional
potion effects) so they're editable without recompiling:

1. **Fighter** — iron sword, leather chestplate + leggings, 2 golden apples
2. **Archer** — bow, 16 arrows, leather armor, iron sword
3. **Tank** — chainmail armor, stone sword, extra golden apple (slower but tankier)
4. **Assassin** — iron sword, feather-falling boots, 1x Invisibility potion (30s), no
   chestplate (fast/sneaky glass-cannon tradeoff)
5. **Support** — leather armor, wooden sword, 2x splash healing potion, extra food

Selection is via `/sg kit <name>` chat command during WAITING/COUNTDOWN only (no GUI —
kept out of scope per YAGNI; a chest-menu GUI can be added later if wanted). Kit items are
applied to the player's inventory at the teleport-to-spawn step ending COUNTDOWN. Players
who never select a kit get a configured default kit (Fighter).

## Stats & Leaderboard

`PlayerStats` per UUID: `kills`, `wins`, `gamesPlayed` (win rate derived, not stored).
`StatsManager` keeps the authoritative in-memory map backed by `playerstats.yml`.
`/sg leaderboard [kills|wins]` (default: kills) sorts the in-memory map descending and
prints the top 10 with rank, name, and value.

## Scoreboard

`ScoreboardManager` builds one sidebar `Scoreboard`/`Objective` per player (native Bukkit
scoreboard API — no packet libraries), refreshed each tick with: current phase, players
remaining, border status/timer, and the viewing player's kill count this match.

## Config (`config.yml`) — tunables

- `min-players`, `max-players`
- `countdown-seconds`, `grace-seconds`
- `border-shrink-start-seconds` (time into ACTIVE before shrink begins),
  `border-shrink-duration-seconds`, `border-size-start`, `border-size-min`
- `deathmatch-player-threshold`
- `arena.world`, `arena.spawn-points`, `arena.border-center`, `arena.lobby-location`
- `kits.<name>.items[]`, `kits.<name>.effects[]`
- `loot.common-items[]` (material + weight + min/max count), `loot.rare-items[]`,
  `loot.common-chance` (default 0.70), `loot.rolls-per-chest` (min/max)

## Error Handling

- Config is validated on load and on `/sg reload`: missing/invalid arena world, empty
  spawn-point list, or malformed loot table entries are logged clearly and the plugin
  refuses to start a match (stays in a disabled-game state) rather than throwing at
  runtime mid-game.
- Player disconnects mid-match are handled as alive-count removals, not exceptions.

## Testing Approach

No unit-test framework dependency added (not warranted for this scope — Bukkit's game
loop is impractical to unit test without heavy mocking, and Mockito is more infrastructure
than a plugin this size needs). Verification is: `mvn package` compiles a loadable jar, plus
a manual end-to-end checklist run on a real Purpur 1.21.x test server covering the full
lobby → countdown → grace → active → border shrink → deathmatch → winner → reset cycle,
loot chest refill contents, kit selection/application, stat persistence across a restart,
and `/sg leaderboard` output.

## Explicit Non-Goals (per original scope)

- No map voting / multi-arena selection (fixed arena via config)
- No cosmetics shop, chat formatting, or economy integration
- No GUI kit selector (chat command only)
- No database (YAML only, per storage reasoning above)
