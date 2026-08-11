package net.lasse.survivalgames.listeners;

import net.lasse.survivalgames.game.GameManager;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;

public class PlayerDamageListener implements Listener {

    private final GameManager gameManager;

    public PlayerDamageListener(GameManager gameManager) {
        this.gameManager = gameManager;
    }

    @EventHandler
    public void onEntityDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;

        // Everything below is arena-scoped. A player standing in any other world is none of
        // this plugin's business, so bail out before cancelling anything — otherwise every
        // non-participant on the server (which is everyone, between matches) would be
        // permanently invulnerable everywhere.
        if (!gameManager.isInArena(victim)) return;

        if (!gameManager.isParticipant(victim.getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        // Damage (PvP and environmental alike) only counts during the three combat phases;
        // WAITING/COUNTDOWN/GRACE/ENDING/RESETTING are all no-damage so nobody dies before
        // or after the part of the match that's supposed to count.
        if (!gameManager.isCombatPhase()) {
            event.setCancelled(true);
            return;
        }

        if (event instanceof EntityDamageByEntityEvent byEntity) {
            Entity damager = byEntity.getDamager();
            if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) {
                damager = shooter;
            }
            if (damager instanceof Player attacker && !gameManager.isAlive(attacker.getUniqueId())) {
                event.setCancelled(true);
            }
        }
    }
}
