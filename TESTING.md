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
