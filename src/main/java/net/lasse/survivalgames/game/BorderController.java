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
