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
        if (!inArenaWorld(player, arena)) return;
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
        // NOTE: saveConfig() rewrites config.yml from the in-memory tree, which strips every
        // comment from the file. That is a Bukkit YAML limitation with no in-place-edit
        // alternative in the Paper API, and adding a comment-preserving YAML library is out
        // of scope for this plugin's no-extra-dependencies constraint. Admins who want to
        // keep the documented default config's comments should edit config.yml by hand and
        // run /sg reload instead of using /sg setspawn and /sg setborder (documented in README).
        plugin.saveConfig();
        Messages.send(sender, "Added spawn point #" + arena.getSpawnPoints().size());
    }

    // Locations are stored as bare x/y/z under `arena`, implicitly in `arena.world`. Capturing
    // a location from another world would silently write coordinates that later get resolved
    // against the arena world — cross-world teleports at match start, and a WorldBorder centre
    // set from raw x/z belonging to a completely different map. Refuse rather than corrupt.
    private boolean inArenaWorld(Player player, Arena arena) {
        if (player.getWorld().equals(arena.getWorld())) return true;
        Messages.send(player, "You must be in the arena world ('" + arena.getWorld().getName()
                + "') to run this command. You are currently in '" + player.getWorld().getName() + "'.");
        return false;
    }

    private void handleSetBorder(CommandSender sender) {
        if (!sender.hasPermission("survivalgames.admin")) { Messages.send(sender, "No permission."); return; }
        if (!(sender instanceof Player player)) { Messages.send(sender, "Players only."); return; }
        if (!gameManager.isArenaValid()) { Messages.send(sender, "Arena not configured; set 'arena.world' first."); return; }

        Arena arena = gameManager.getArena();
        if (!inArenaWorld(player, arena)) return;
        Location loc = player.getLocation();
        arena.setBorderCenter(loc);
        plugin.getConfig().set("arena.border-center.x", loc.getX());
        plugin.getConfig().set("arena.border-center.y", loc.getY());
        plugin.getConfig().set("arena.border-center.z", loc.getZ());
        // See handleSetSpawn: saveConfig() strips all comments from config.yml.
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
