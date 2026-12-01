package com.walrusone.skywarsreloaded.listeners;

import com.walrusone.skywarsreloaded.utilities.Party;
import org.bukkit.event.EventHandler;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.database.DataStorage;
import com.walrusone.skywarsreloaded.game.GameMap;
import com.walrusone.skywarsreloaded.managers.MatchManager;
import com.walrusone.skywarsreloaded.managers.PlayerStat;

import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.Listener;

public class PlayerQuitListener implements Listener
{
    @EventHandler
    public void onPlayerQuit(final PlayerQuitEvent a1) {
		a1.setQuitMessage(null);
		PlayerStat.clearScoreboard(a1.getPlayer());
		SkyWarsReloaded.getIC().destroyNow(a1.getPlayer());

		Party party = Party.getParty(a1.getPlayer());
		if (party != null) {
			party.removeMember(a1.getPlayer());
		}
		final GameMap gameMap = MatchManager.get().getPlayerMap(a1.getPlayer());
		if (gameMap != null) {
			MatchManager.get().playerLeave(a1.getPlayer(), DamageCause.CUSTOM, true, true, true, true);
		}
		MatchManager.get().onArenaDisconnect(a1.getPlayer());
		PlayerStat stat = PlayerStat.getPlayerStats(a1.getPlayer());
		if (stat != null) {
			DataStorage.get().saveStats(stat);
			stat.endSession(a1.getPlayer(), gameMap == null ? 5L : 20L);
		}
	}
}
