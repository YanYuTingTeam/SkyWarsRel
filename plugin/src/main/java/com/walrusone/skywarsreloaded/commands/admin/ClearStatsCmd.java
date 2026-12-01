package com.walrusone.skywarsreloaded.commands.admin;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.UUID;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.commands.BaseCmd;
import com.walrusone.skywarsreloaded.database.DataStorage;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import com.walrusone.skywarsreloaded.managers.MatchManager;
import com.walrusone.skywarsreloaded.utilities.Messaging;

public class ClearStatsCmd extends BaseCmd { 
	
	public ClearStatsCmd(String t) {
		type = t;
		forcePlayer = false;
		cmdName = "clearstats";
		alias = new String[]{"cs"};
		argLength = 2; //counting cmdName
	}

	@Override
	public boolean run() {
		final CommandSender caller = sender;
		final String playerName = ChatColor.stripColor(args[1]);
		for (Player online : Bukkit.getOnlinePlayers()) {
			if (playerName.equalsIgnoreCase(ChatColor.stripColor(online.getName()))) {
				clearOnline(caller, playerName, online);
				return true;
			}
		}

		SkyWarsReloaded plugin = SkyWarsReloaded.get();
		Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
			UUID matchedId = null;
			for (OfflinePlayer offline : Bukkit.getOfflinePlayers()) {
				if (playerName.equalsIgnoreCase(ChatColor.stripColor(offline.getName()))) {
					matchedId = offline.getUniqueId();
					break;
				}
			}
			final UUID id = matchedId;
			Bukkit.getScheduler().runTask(plugin, () -> {
				if (id == null) {
					caller.sendMessage(new Messaging.MessageFormatter().format("command.player-not-found"));
					return;
				}
				Player online = Bukkit.getPlayer(id);
				if (online != null) {
					clearOnline(caller, playerName, online);
				} else {
					PlayerStat.discardOfflineStats(id);
					DataStorage.get().removePlayerData(id.toString(), cleared ->
							sendResult(caller, playerName, cleared));
				}
			});
		});
		return true;
	}

	private void clearOnline(CommandSender caller, String playerName, Player online) {
		PlayerStat stats = PlayerStat.getPlayerStats(online);
		if (stats == null || !stats.isInitialized()) {
			caller.sendMessage(new Messaging.MessageFormatter().format("command.stats-loading"));
			return;
		}
		if (MatchManager.get().getPlayerMap(online) != null || MatchManager.get().hasPendingRating(online)) {
			caller.sendMessage(new Messaging.MessageFormatter().format("error.elochange"));
			return;
		}
		stats.clear();
		DataStorage.get().saveStats(stats);
		sendResult(caller, playerName, true);
	}

	private void sendResult(CommandSender caller, String playerName, boolean cleared) {
		caller.sendMessage(new Messaging.MessageFormatter().setVariable("player", playerName)
				.format(cleared ? "command.stats-cleared" : "command.stats-clear-failed"));
	}
}
