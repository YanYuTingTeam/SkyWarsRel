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
import org.bukkit.scheduler.BukkitRunnable;

public class PlayerQuitListener implements Listener
{
    @EventHandler
    public void onPlayerQuit(final PlayerQuitEvent a1) {
		a1.setQuitMessage(null);
		PlayerStat.clearScoreboard(a1.getPlayer());
		SkyWarsReloaded.getIC().destroyNow(a1.getPlayer());

		final String id = a1.getPlayer().getUniqueId().toString();
		Party party = Party.getParty(a1.getPlayer());
		if (party != null) {
			party.removeMember(a1.getPlayer());
		}
		final GameMap gameMap = MatchManager.get().getPlayerMap(a1.getPlayer());
		if (gameMap == null) {
			final PlayerStat statNoGame = PlayerStat.getPlayerStats(id);
			if (statNoGame != null) {
				if (SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled")) {
					DataStorage.get().saveStats(statNoGame);
				} else {
					new BukkitRunnable() {
						@Override
						public void run() {
							DataStorage.get().saveStats(statNoGame);
						}
					}.runTaskAsynchronously(SkyWarsReloaded.get());
				}
			}
			new BukkitRunnable() {
				@Override
				public void run() {
					PlayerStat.removePlayer(id);
				}
			}.runTaskLater(SkyWarsReloaded.get(), 5);
			return;
		}

		final PlayerStat statBeforeLeave = PlayerStat.getPlayerStats(id);
		if (statBeforeLeave != null) {
			if (SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled")) {
				DataStorage.get().saveStats(statBeforeLeave);
			} else {
				new BukkitRunnable() {
					@Override
					public void run() {
						DataStorage.get().saveStats(statBeforeLeave);
					}
				}.runTaskAsynchronously(SkyWarsReloaded.get());
			}
		}

		MatchManager.get().playerLeave(a1.getPlayer(), DamageCause.CUSTOM, true, true, true);

		if (PlayerStat.getPlayerStats(id) != null) {
			new BukkitRunnable() {
				@Override
				public void run() {
					PlayerStat.removePlayer(id);
				}
			}.runTaskLater(SkyWarsReloaded.get(), 20);
		}
	}
}
