package com.walrusone.skywarsreloaded.commands.player;

import java.util.List;
import java.util.Locale;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.commands.BaseCmd;
import com.walrusone.skywarsreloaded.enums.LeaderType;
import com.walrusone.skywarsreloaded.managers.Leaderboard;
import com.walrusone.skywarsreloaded.managers.Leaderboard.LeaderData;
import com.walrusone.skywarsreloaded.utilities.Messaging;

public class SWTopCmd extends BaseCmd { 
	
	
	
	public SWTopCmd(String t) {
		type = t;
		forcePlayer = true;
		cmdName = "top";
		alias = new String[]{"leaderboard"};
		argLength = 2; //counting cmdName
	}

	@Override
	public boolean run() {
		String requested = args[1].toUpperCase(Locale.ROOT);
		if (SkyWarsReloaded.get().getUseable().contains(requested)) {
			LeaderType type = LeaderType.valueOf(requested);
			Leaderboard leaderboard = SkyWarsReloaded.getLB();
			if (leaderboard == null || !leaderboard.loaded(type)) {
				player.sendMessage(new Messaging.MessageFormatter().format("leaderboard.updating"));
				return true;
			}
			player.sendMessage(new Messaging.MessageFormatter().format("leaderboard.header"));
	        final List<LeaderData> top = leaderboard.getTopList(type);
	        player.sendMessage(new Messaging.MessageFormatter().format("leaderboard.header2"));
	        if (top.size() == 0) {
	        	player.sendMessage(new Messaging.MessageFormatter().format("leaderboard.no-data"));
	        }
	        for (int i = 0; i < top.size(); ++i) {
	            final LeaderData playerData = top.get(i);
	            player.sendMessage(new Messaging.MessageFormatter().setVariable("rank", "" + (i + 1)).
	            		setVariable("player", playerData.getName()).
	            		setVariable("elo", "" + playerData.getElo()).
	            		setVariable("wins", "" + playerData.getWins()).
	            		setVariable("losses", "" + playerData.getLoses()).
	            		setVariable("kills", "" + playerData.getKills()).
	            		setVariable("deaths", "" + playerData.getDeaths()).
	            		setVariable("xp", "" + playerData.getXp()).
	            		format("leaderboard.player-data"));
	        }
	        player.sendMessage(new Messaging.MessageFormatter().format("leaderboard.footer"));
			return true;
		} else {
			String types = String.join(", ", SkyWarsReloaded.get().getUseable());
			player.sendMessage(new Messaging.MessageFormatter().setVariable("validtypes", types).format("leaderboard.invalidtype"));
			return false;
		}	
	}
}
