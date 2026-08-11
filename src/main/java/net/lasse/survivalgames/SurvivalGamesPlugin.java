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
        // Floored at 1 tick: a config typo of `autosave-minutes: 0` (or a negative value)
        // would otherwise ask the scheduler for a zero/sub-tick period, i.e. a full-file
        // stats rewrite on every server tick.
        long autosaveTicks = Math.max(1L, 20L * 60L * getConfig().getInt("autosave-minutes", 5));
        statsManager.startAutosave(autosaveTicks);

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
