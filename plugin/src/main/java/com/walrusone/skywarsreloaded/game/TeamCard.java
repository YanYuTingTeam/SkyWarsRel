package com.walrusone.skywarsreloaded.game;

import java.util.ArrayList;
import java.util.UUID;

import com.walrusone.skywarsreloaded.utilities.Util;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Team;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import com.walrusone.skywarsreloaded.menus.gameoptions.objects.CoordLoc;

public class TeamCard {
	private ArrayList<PlayerCard> playerCards = new ArrayList<>();
    private ArrayList<UUID> dead = new ArrayList<>();
	private CoordLoc spawn;
	private GameMap gMap;
	private int place;
	private String prefix;
	private Team team;
	private byte bColor;
	private String name;
	private int position;
	
	TeamCard(int size, CoordLoc spawn, GameMap gameMap, String prefix, String color, int pos) {
		this.spawn = spawn;
		this.gMap = gameMap;
		this.place = 1;
		this.prefix = prefix;
		this.name = prefix + color;
		String col = color.replaceAll("\\s","").toLowerCase();
		this.bColor = Util.get().getByteFromColor(col);
		this.position = pos - 1;
		for (int i = 0; i < size; i++) {
			playerCards.add(new PlayerCard(this, null, -1));
		}
	}

	void updateCard(int size) {
		if (size >  playerCards.size()) {
			for (int i = playerCards.size(); i < size; i++) {
				playerCards.add(new PlayerCard(this, null, -1));
			}
		} else {
			while (size < playerCards.size()) {
				playerCards.remove(playerCards.size()-1);
			}
		}
	}
	
	public int getSize() {
		return playerCards.size();
	}
	
	public int getFullCount() {
		int x = 0;
		for (PlayerCard pCard: playerCards) {
			if (pCard.getUUID() == null) {
				x++;
			}
		}
		return x;
	}
	
	int getPlace() {
		return this.place;
	}
	
	public void setPlace(int x) {
		this.place = x;
	}
	
	public CoordLoc getSpawn() {
		return this.spawn;
	}

	public GameMap getGameMap() {
		return gMap;
	}

	public ArrayList<PlayerCard> getPlayerCards() {
		return playerCards;
	}

	TeamCard sendReservation(Player player, PlayerStat ps) {
		if (player != null && ps != null && ps.isInitialized() && team != null && gMap.getCage() != null) {
			for (PlayerCard pCard: playerCards) {
				if (pCard.getUUID() == null && spawn != null) {
					pCard.setPlayer(player);
					pCard.setPreElo(ps.getElo());
					boolean reserved = false;
					try {
						reserved = gMap.getCage().setGlassColor(gMap, this);
						return reserved ? this : null;
					} finally {
						if (!reserved) {
							pCard.reset();
						}
					}
				}
			}
		}
		return null;
	}
	
	boolean joinGame(Player player) {
		PlayerCard pCard = containsPlayer(player.getUniqueId());
		if (pCard == null || team == null) {
			return false;
		}
		team.addEntry(player.getName());
		gMap.getJoinQueue().add(pCard);
		if (SkyWarsReloaded.getCfg().kitVotingEnabled()) {
			gMap.getKitVoteOption().updateKitVotes();
		}
		return true;
	}

	boolean removePlayer(UUID uuid) {
		PlayerCard pCard = containsPlayer(uuid);
		if (pCard != null) {
			String playerName = SkyWarsReloaded.get().getServer().getOfflinePlayer(uuid).getName();
			if (team != null && playerName != null) {
				team.removeEntry(playerName);
			}
			gMap.getJoinQueue().remove(pCard);
			pCard.reset();
			return true;
		}
		return false;
	}

	void reset() {
		this.place = 1;
		for (PlayerCard pCard: playerCards) {
			pCard.reset();
		}
		updateCard(gMap.getTeamSize());
		this.dead.clear();
	}

	public ArrayList<UUID> getDead() {
		return dead;
	}

	PlayerCard containsPlayer(UUID uuid) {
		for (PlayerCard pCard: playerCards) {
    		if (uuid != null) {
    			if (pCard.getUUID() != null) {
    				if(pCard.getUUID().equals(uuid)) {
            			return pCard;
            		}
    			}
    		}
    	}
		return null;
	}
	
	boolean isFull() {
		return (getFullCount() == 0);
	}

	public int getPlayersSize() {
		int count = 0;
		for (PlayerCard pCard: playerCards) {
			if (pCard.getUUID() != null) {
				count++;
			}
		}
		return count;
	}

	public boolean isElmininated() {
		for (PlayerCard playerCard : playerCards) {
			UUID uuid = playerCard.getUUID();
			if (uuid != null && !dead.contains(uuid)) {
				return false;
			}
		}
		return true;
	}

	public String getPlayerNames() {
		StringBuilder name = new StringBuilder();
		for (PlayerCard pCard: playerCards) {
			if (pCard.getPlayer() != null) {
				name.append(pCard.getPlayer().getDisplayName());
				name.append(", ");
			}
		}
		if (name.length() > 2) {
			return name.substring(0, name.length() -2);
		} else {
			return name.toString();
		}
	}

	public String getTeamName() {
		return name;
	}

	String getPrefix() {
		return prefix;
	}

	public Team getTeam() {
		return team;
	}

	public void setTeam(Team team) {
		this.team = team;
	}

	public byte getByte() {
		return bColor;
	}

	public int getPosition() {
		return position;
	}
}

