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
