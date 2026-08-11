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
