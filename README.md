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

Both `/sg setspawn` and `/sg setborder` require you to be standing in `arena.world`; they
refuse to run from any other world, since arena coordinates are stored as bare x/y/z and are
always resolved against the arena world.

> **Note:** `/sg setspawn` and `/sg setborder` write the value back to `config.yml`, and
> Bukkit's config writer rebuilds the file from its in-memory tree — **all comments in
> `config.yml` are lost** the first time either command is used. This is a Bukkit YAML
> limitation with no workaround in the Paper API alone. If you want to keep the documented
> default config's comments, edit `arena.spawn-points` / `arena.border-center` by hand and run
> `/sg reload` instead.

## Permissions

- `survivalgames.admin` (default: `op`) — start/stop/setspawn/setborder/reload

## Stats storage

Per-player kills/wins/games-played persist in `plugins/SurvivalGames/playerstats.yml`,
keyed by player UUID. Stat changes are applied in memory and the file is written every
`autosave-minutes`, once at the end of each match, and on plugin disable.
