package com.walrusone.skywarsreloaded.game;

import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.enums.Vote;
import com.walrusone.skywarsreloaded.menus.gameoptions.objects.GameKit;

public class PlayerCard {
	
	private UUID uuid;
	private TeamCard tCard;
	private int preElo;
	
	private GameKit kitVote;
	private Vote gameTime;
	private Vote weather;
	private Vote chestVote;
	private Vote modifier;
	private Vote health;

	public PlayerCard(TeamCard tCard, UUID uuid, int BeginningElo) {
		this.uuid = uuid;
		this.preElo = BeginningElo;
		this.tCard = tCard;
		this.kitVote = null;
		this.gameTime = null;
		this.weather = null;
		this.chestVote = null;
		this.modifier = null;
		this.health = null;
	}
	
	public void reset() {
		this.preElo = -1;
		this.kitVote = null;
		this.gameTime = null;
		this.weather = null;
		this.chestVote = null;
		this.modifier = null;
		this.health = null;
		this.uuid = null;
	}

	public void setPlayer (Player player) {
		this.uuid = player.getUniqueId();
	}
	
	public Player getPlayer() {
		if (uuid == null) {
			return null;
		}
		return Bukkit.getPlayer(uuid);
	}
	
	void setPreElo(int x) {
		this.preElo = x;
	}
	
	int getPreElo() {
		return this.preElo;
	}
	
	void setKitVote(GameKit kitVote) {
		this.kitVote = kitVote;
	}
	
	public GameKit getKitVote() {
		return this.kitVote;
	}
	
	public void setGameTime(Vote gameTime) {
		this.gameTime = gameTime;
	}
	
	public void setHealth(Vote health) {
		this.health = health;
	}
	
	public Vote getVote(String type) {
		if (type.equalsIgnoreCase("time")) {
			return this.gameTime;
		} else if (type.equalsIgnoreCase("chest")) {
			return this.chestVote;
		} else if (type.equalsIgnoreCase("weather")) {
			return this.weather;
		} else if (type.equalsIgnoreCase("modifier")) {
			return this.modifier;
		} else if (type.equalsIgnoreCase("health")) {
			return this.health;
		}
		return null;
	}
		
	public void setWeather(Vote weather) {
		this.weather = weather;
	}
	
	public void setChestVote(Vote chestVote) {
		this.chestVote = chestVote;
	}
		
	public void setModifier(Vote modifier) {
		this.modifier = modifier;
	}
		
	public int calculateEloChange() {
		return calculateEloChange("hyt".equalsIgnoreCase(SkyWarsReloaded.getCfg().getEloMode()));
	}

	int calculateEloChange(boolean hyt) {
		GameMap gameMap = tCard.getGameMap();
		int players = gameMap.getPlayerCount();
		if (gameMap.getTeamSize() != 1 || players <= 1 || uuid == null) {
			return 0;
		}

		float k = 32F / (hyt ? players : players - 1);
		int place = tCard.getPlace();
		float sum = 0;
		for (TeamCard team : gameMap.getTeamCards()) {
			if (team.getPlayerCards().isEmpty()) {
				continue;
			}
			PlayerCard opponent = team.getPlayerCards().get(0);
			if (opponent.getUUID() == null || opponent.getUUID().equals(uuid)) {
				continue;
			}
			int opponentPlace = team.getPlace();
			float result = place < opponentPlace ? 1F : place == opponentPlace ? 0.5F : 0F;
			long ratingDifference = (long) opponent.getPreElo() - preElo;
			float expected = 1F / (1F + (float) Math.pow(hyt ? 18 : 10, ratingDifference / (hyt ? 4800F : 400F)));
			float pairChange = k * (result - expected);
			sum += hyt ? pairChange : Math.round(pairChange);
		}
		if (!hyt) {
			return (int) sum;
		}
		double taper = Math.max(0D, Math.min(1D, (preElo - 3000D) / 2000D));
		float gainMult = (float) (2.5D - 1.2D * taper);
		float placeBonus = (float) (2D * (1D - taper));
		float change = Math.round(sum);
		if (change > 0) {
			change *= gainMult;
		} else if (change < 0) {
			if (preElo < 1800) {
				change *= 0.8F;
			}
			change *= 1.3F;
		}
		change += (players - place) * placeBonus;
		if (place == 1 && preElo > 0) {
			change = Math.max(change, Math.round(22500F / preElo));
		}
		return Math.round(change);
	}

	public UUID getUUID() {
		return uuid;
	}
	
	public TeamCard getTeamCard() {
		return tCard;
	}
}
