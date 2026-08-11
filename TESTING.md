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
- [ ] Reducing alive players to `deathmatch-player-threshold` *during `ACTIVE`* (before the
      border ever starts shrinking) also triggers `DEATHMATCH` immediately, without waiting
      out the rest of `ACTIVE` or a full border shrink.
- [ ] With two survivors who deliberately never engage, `DEATHMATCH` force-ends after
      `deathmatch-timeout-seconds` and declares the survivor with the most kills the winner
      (either survivor if both have zero) — the match never stalls.
- [ ] Killing all but one player ends the match: winner announced, `ENDING` phase holds for
      `ending-display-seconds`, then `RESETTING` returns everyone to the lobby location and
      the world border resets to `border-size-start`.
- [ ] After `reset-delay-seconds`, phase returns to `WAITING` and a new match can be started.
- [ ] Dying mid-match puts the victim in spectator mode at the arena's spectate point (above
      the border center), not at the world spawn or the lobby; they can fly around and watch.
- [ ] A player who *never* joined the match respawns at the lobby location instead.
- [ ] Play a second match back-to-back with a player who survived the first one: they start
      the new match at full health, full hunger, zero XP, not on fire, and with no leftover
      potion effects from the previous match or from their previous kit.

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

## 9. Admin commands and permissions

- [ ] As an op, `/sg start` with players in the lobby but `min-players` not yet reached
      force-starts the countdown; with an empty lobby or an invalid arena it refuses with a
      message instead of starting a broken match.
- [ ] As an op, `/sg stop` mid-match immediately jumps to `RESETTING`: everyone is returned to
      the lobby in adventure mode, the border resets, and the phase reaches `WAITING`.
- [ ] As a **non-op** player, each of `/sg start`, `/sg stop`, `/sg setspawn`, `/sg setborder`
      and `/sg reload` replies "No permission." and has no effect.
- [ ] As a non-op player, `/sg join`, `/sg leave`, `/sg kit` and `/sg leaderboard` still work.
- [ ] Standing in a world that is **not** `arena.world`, `/sg setspawn` and `/sg setborder`
      both refuse with a message naming both worlds, and do not modify `config.yml`.
- [ ] Standing in `arena.world`, both commands succeed and the new values survive `/sg reload`.
      (Expected side effect: `config.yml`'s comments are stripped by Bukkit's config writer —
      see README. Take a backup of the commented file first if you want to keep it.)

## 10. Disconnect and reconnect

- [ ] Disconnecting mid-match drops the player from the alive count (scoreboard "Alive"
      decrements for everyone else) with no kill credited to anybody.
- [ ] If that disconnect leaves one player alive, the match ends normally with that player as
      the winner.
- [ ] Reconnecting after a mid-match disconnect puts the player straight into spectator mode at
      the arena spectate point — **not** standing in the arena in survival with their kit.
- [ ] Confirm the reconnected player cannot be killed for free gear: they hold no dropped
      loot, other players cannot damage them, and no kill is credited for attacking them.
- [ ] Reconnecting does not eliminate them a second time (the alive count does not change
      again) and does not double-count anything on the leaderboard.
- [ ] A player who never joined the match, logging in inside the arena world while a match is
      running, is moved to the lobby location.
- [ ] A player logging in to any *other* world on the server is not moved, not put into
      spectator, and is otherwise untouched by the plugin.

## 11. Block protection and world scoping

- [ ] With no match running, an ordinary (non-op) player can freely break and place blocks in
      the arena world — the documented map-building workflow is not blocked.
- [ ] During a match, an alive participant inside the arena can break and place blocks.
- [ ] During a match, an eliminated/spectating participant cannot break or place blocks.
- [ ] During a match, a player in any *other* world can break and place blocks completely
      normally — the plugin does not freeze blocks server-wide.
- [ ] An op (`survivalgames.admin`) can always break and place blocks, including inside the
      arena during a live match.
- [ ] A player in another world takes normal damage (fall, mobs, PvP) at every phase of an
      arena match — the plugin never makes off-arena players invulnerable.

## 12. Scoreboard

- [ ] The sidebar appears only for players who are in the lobby, alive, or eliminated-
      spectating. A player who never ran `/sg join` never gets an SG sidebar.
- [ ] The "Time" line shows a sensible, counting-down, non-zero value in **every** phase,
      including the three combat phases: `ACTIVE` shows "Border in" counting down to the
      shrink, `BORDER_SHRINK` shows "Shrink ends", `DEATHMATCH` shows "Sudden death" counting
      down to `deathmatch-timeout-seconds`. No phase is stuck showing `0s`.
- [ ] "Phase", "Alive" and "Your kills" all update within a second of the underlying change,
      with no duplicate or leftover lines accumulating on the sidebar.
- [ ] After `RESETTING` completes, ex-participants get their previous (server/main) scoreboard
      back rather than keeping a stale SG sidebar.
- [ ] If another plugin sets a scoreboard or nametag colours, a non-participant's is never
      overwritten, and a participant's is not re-clobbered once per second.
