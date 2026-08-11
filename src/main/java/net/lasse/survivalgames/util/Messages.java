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
