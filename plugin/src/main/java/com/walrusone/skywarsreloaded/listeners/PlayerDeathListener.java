package com.walrusone.skywarsreloaded.listeners;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.entity.Player;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.enums.MatchState;
import com.walrusone.skywarsreloaded.game.GameMap;
import com.walrusone.skywarsreloaded.game.PlayerData;
import com.walrusone.skywarsreloaded.game.PlayerCard;
import com.walrusone.skywarsreloaded.managers.MatchManager;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import com.walrusone.skywarsreloaded.menus.gameoptions.objects.CoordLoc;
import com.walrusone.skywarsreloaded.utilities.Util;

import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.Listener;

public class PlayerDeathListener implements Listener
{
	
	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath2(final PlayerDeathEvent v2) {
        final GameMap gameMap = MatchManager.get().getPlayerMap(v2.getEntity());

        if (gameMap == null) {
            return;
        }

        if (gameMap.getMatchState() == MatchState.ENDING) {
            final Player player = v2.getEntity();
            v2.setKeepInventory(true);
            v2.setKeepLevel(true);
            v2.setDroppedExp(0);
            v2.getDrops().clear();
            v2.setDeathMessage("");
            new BukkitRunnable() {
                @Override
                public void run() {
                    Util.get().respawnPlayer(player);
                }
            }.runTaskLater(SkyWarsReloaded.get(), 3L);
            return;
        }
         
        final Player player = v2.getEntity();
        v2.getEntity().getInventory().clear();
        v2.getEntity().getInventory().setArmorContents(null);
        
        DamageCause damageCause = DamageCause.CUSTOM;
		if (v2.getEntity().getLastDamageCause() != null) {
			damageCause = v2.getEntity().getLastDamageCause().getCause();
		} 
		final DamageCause dCause = damageCause;
		v2.setDeathMessage("");
		
        MatchManager.get().playerLeave(player, dCause, false, true, true);
    }
    
    @EventHandler
    public void onRespawn(final PlayerRespawnEvent a1) {
        final GameMap aliveMap = MatchManager.get().getPlayerMap(a1.getPlayer());
        if (aliveMap != null && aliveMap.getMatchState() == MatchState.ENDING) {
            PlayerCard playerCard = aliveMap.getPlayerCard(a1.getPlayer());
            CoordLoc spawn = playerCard == null ? null : playerCard.getTeamCard().getSpawn();
            World world = aliveMap.getCurrentWorld();
            if (spawn != null && world != null) {
                a1.setRespawnLocation(new Location(world, spawn.getX() + 0.5, spawn.getY() + 2, spawn.getZ() + 0.5));
                return;
            }
        }

        final PlayerData pData = PlayerData.getPlayerData(a1.getPlayer().getUniqueId());
        if (pData != null) {
        	if (SkyWarsReloaded.getCfg().spectateEnable()) {
            	final GameMap gMap = MatchManager.get().getDeadPlayerMap(a1.getPlayer());
            	if (gMap != null) {
                    World world = gMap.getCurrentWorld();
                    Location respawn = new Location(world, 0, 95, 0);
                    a1.setRespawnLocation(respawn);
                    new BukkitRunnable() {
                        public void run() {
                            MatchManager.get().addSpectator(gMap, a1.getPlayer());
                        }
                    }.runTaskLater(SkyWarsReloaded.get(), 15L);
                }
        	} else {
        		final GameMap gMap = MatchManager.get().getDeadPlayerMap(a1.getPlayer());
                if (gMap != null) {
                    World world = gMap.getCurrentWorld();
                    Location respawn = new Location(world, 0, 200, 0);
                    a1.setRespawnLocation(respawn);
                    new BukkitRunnable() {
                        public void run() {
                            pData.restore(false);
                            PlayerData.getPlayerData().remove(pData);
                        }
                    }.runTaskLater(SkyWarsReloaded.get(), 15L);
                }
        	}
        }
        if (Util.get().isSpawnWorld(a1.getPlayer().getWorld())) {
        	a1.setRespawnLocation(SkyWarsReloaded.getCfg().getSpawn());
           	PlayerStat.updatePlayer(a1.getPlayer().getUniqueId().toString());
        }
    }
}
