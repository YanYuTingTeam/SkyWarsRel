package com.walrusone.skywarsreloaded.managers;

import java.util.UUID;

import com.walrusone.skywarsreloaded.enums.GameType;
import com.walrusone.skywarsreloaded.game.PlayerData;
import com.walrusone.skywarsreloaded.utilities.MatchUtils;
import com.walrusone.skywarsreloaded.utilities.Messaging;
import com.walrusone.skywarsreloaded.utilities.PatrolUtils;
import com.walrusone.skywarsreloaded.utilities.Util;
import com.walrusone.skywarsreloaded.utilities.VaultUtils;
import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.database.DataStorage;

import org.bukkit.GameMode;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;

public class PlayerStat
{
    
	public static final int STARTING_ELO = 1500;
	private static final ConcurrentHashMap<String, PlayerStat> players = new ConcurrentHashMap<>();
	private static final int MAX_RETRY = 30;
	private static HashMap<Player, Scoreboard> scoreboards = new HashMap<>();
    private final String uuid;
    private Player player;
    private boolean restoringPreviousMatch;
    private String playername;
    private int wins;
    private int losts;
    private int kills;
    private int deaths;
    private int elo = STARTING_ELO;
    private int lastQueuedElo = STARTING_ELO;
    private int xp;
    private int runcount;
    private String particleEffect;
    private String projectileEffect;
    private String glassColor;
    private String killSound;
    private String winSound;
    private String taunt;
    private volatile boolean initialized;
    private PermissionAttachment perms;
    
    private PlayerStat(final Player player) {
        this.uuid = player.getUniqueId().toString();
    }

    public static void startSession(Player player) {
        String id = player.getUniqueId().toString();
        PlayerStat stat = players.computeIfAbsent(id, ignored -> new PlayerStat(player));
        if (stat.player == player) {
            return;
        }
        stat.player = player;
        stat.playername = player.getName();
        stat.perms = player.addAttachment(SkyWarsReloaded.get());
        PlayerData previousMatch = PlayerData.getPlayerData(player.getUniqueId());
        stat.restoringPreviousMatch = previousMatch != null && previousMatch.isRestoreOnRespawn();
        if (stat.restoringPreviousMatch) {
            Bukkit.getScheduler().runTaskLater(SkyWarsReloaded.get(), () -> {
                if (Bukkit.getPlayer(player.getUniqueId()) == player) {
                    MatchManager.get().restoreAfterReconnect(player);
                }
            }, 2L);
        }
        if (stat.isInitialized()) {
            stat.scheduleInitialJoin();
        } else {
            DataStorage.get().loadStats(stat);
        }
        if (SkyWarsReloaded.getCfg().economyEnabled()) {
            DataStorage.get().loadperms(stat);
        }
        if (Util.get().isSpawnWorld(player.getWorld())) {
            updatePlayer(id);
        }
    }

    private void scheduleInitialJoin() {
        if (restoringPreviousMatch) {
            return;
        }
        final Player joiningPlayer = player;
        new BukkitRunnable() {
            @Override
            public void run() {
                if (players.get(uuid) != PlayerStat.this || player != joiningPlayer || !joiningPlayer.isOnline()) {
                    return;
                }
                MatchUtils.handlePendingPlayer(joiningPlayer);
                if (SkyWarsReloaded.getCfg().bungeeMode() && !PatrolUtils.isPatrolling(joiningPlayer)
                        && MatchManager.get().getPlayerMap(joiningPlayer) == null
                        && !MatchManager.get().joinGame(joiningPlayer, GameType.ALL)) {
                    SkyWarsReloaded.get().sendBungeeMsg(joiningPlayer, "Connect", SkyWarsReloaded.getCfg().getBungeeLobby());
                }
            }
        }.runTaskLater(SkyWarsReloaded.get(), 2L);
    }

    public void endSession(final Player quittingPlayer, long delay) {
        if (player != quittingPlayer) {
            return;
        }
        new BukkitRunnable() {
            @Override
            public void run() {
                if (player == quittingPlayer && !quittingPlayer.isOnline()) {
                    players.remove(uuid, PlayerStat.this);
                }
            }
        }.runTaskLater(SkyWarsReloaded.get(), delay);
    }

    public static void discardOfflineStats(UUID uuid) {
        players.remove(uuid.toString());
    }
    
    public static void updatePlayer(final String uuid) {
        updatePlayer(uuid, 0);
    }

    private static void updatePlayer(final String uuid, final int retry) {
    	new BukkitRunnable() {
            public void run() {
                PlayerStat ps = PlayerStat.getPlayerStats(uuid);
            	if (ps == null) {
            		this.cancel();
            	} else if (ps.isInitialized()) {
            		final Player player = SkyWarsReloaded.get().getServer().getPlayer(UUID.fromString(uuid));
					if (player != null) {
						new BukkitRunnable() {
							@Override
							public void run() {
                                if (!MatchManager.get().isCurrentPlayer(player) || player.isDead()
                                        || player.getHealth() <= 0 || PatrolUtils.isPatrolling(player)) {
                                    return;
                                }
                                PlayerData matchData = PlayerData.getPlayerData(player.getUniqueId());
                                if (matchData != null && matchData.isRestoreOnRespawn()) {
                                    return;
                                }
								if (Util.get().isSpawnWorld(player.getWorld())) {
									if (MatchManager.get().getPlayerMap(player) != null) {
										return;
									}
									
									if(SkyWarsReloaded.getCfg().protectLobby()) {
										player.setGameMode(GameMode.ADVENTURE);
										player.setHealth(20);
										player.setFoodLevel(20);
										player.setSaturation(20);
										player.setFireTicks(0);
										player.resetPlayerTime();
										player.resetPlayerWeather();
									}
									PlayerStat pStats = PlayerStat.getPlayerStats(player);
									if (pStats != null && SkyWarsReloaded.getCfg().displayPlayerExeperience()) {
										Util.get().setPlayerExperience(player, pStats.getXp());
									}
									if (SkyWarsReloaded.get().isEnabled() && SkyWarsReloaded.getCfg().lobbyBoardEnabled()) {
										getScoreboard(player);
										player.setScoreboard(getPlayerScoreboard(player));
									}
									if (SkyWarsReloaded.getCfg().optionsMenuEnabled()) {
										player.getInventory().setItem(SkyWarsReloaded.getCfg().getOptionsSlot(), SkyWarsReloaded.getIM().getItem("optionselect"));
									}
									if (SkyWarsReloaded.getCfg().joinMenuEnabled() && player.hasPermission("sw.join")) {
										player.getInventory().setItem(SkyWarsReloaded.getCfg().getJoinSlot(), SkyWarsReloaded.getIM().getItem("joinselect"));
									}
									if (SkyWarsReloaded.getCfg().spectateMenuEnabled() && player.hasPermission("sw.spectate")) {
										player.getInventory().setItem(SkyWarsReloaded.getCfg().getSpectateSlot(), SkyWarsReloaded.getIM().getItem("spectateselect"));
									}
									player.updateInventory();
								}
							}
						}.runTask(SkyWarsReloaded.get());
            		} else {
            			this.cancel();
            		}
            	} else if (retry >= MAX_RETRY) {
            		SkyWarsReloaded.get().getLogger().warning("updatePlayer retry limit reached for " + uuid);
            		this.cancel();
            	} else {
            		updatePlayer(uuid, retry + 1);
            	}
            }
        }.runTaskLaterAsynchronously(SkyWarsReloaded.get(), 10L);
    }
       
    public static Collection<PlayerStat> getPlayers() {
        return new ArrayList<>(PlayerStat.players.values());
    }
    
    public static void setPlayers(final Collection<PlayerStat> playerData) {
        if (playerData == null) {
            return;
        }
        PlayerStat.players.clear();
        for (final PlayerStat pData : playerData) {
            if (pData != null && pData.getId() != null) {
                PlayerStat.players.putIfAbsent(pData.getId(), pData);
            }
        }
    }
    
    public static PlayerStat getPlayerStats(final String playerData) {
        if (playerData == null) {
            return null;
        }
        return PlayerStat.players.get(playerData);
    }
    
    public static PlayerStat getPlayerStats(final Player player) {
        if (player == null) {
            return null;
        }
        String uuid = player.getUniqueId().toString();
        return PlayerStat.players.get(uuid);
    }
    
    public static PlayerStat getPlayerStats(final UUID uuid) {
        if (uuid == null) {
            return null;
        }
        return PlayerStat.players.get(uuid.toString());
    }
    
    public String getId() {
        return this.uuid;
    }
    
    public int getWins() {
        return this.wins;
    }
    
    public void setWins(final int a1) {
        this.wins = a1;
    }
    
    public int getKills() {
        return this.kills;
    }
    
    public int getXp() {
    	return this.xp;
    }
    
    public void setXp(int x) {
    	this.xp = x;
    }
    
    public int getRunCount() {
    	return this.runcount;
    }
    
    public void setRunCount(int runCount) {
    	this.runcount = runCount;
    }
    
    public void incrementRunCount() {
    	this.runcount++;
    }
    
    public void setKills(final int a1) {
        this.kills = a1;
    }
    
    public int getDeaths() {
        return this.deaths;
    }
    
    public void setDeaths(final int a1) {
        this.deaths = a1;
    }
        
    public int getElo() {
        return this.elo;
    }
    
    public void setElo(final int a1) {
        this.elo = a1;
    }
    
    public int getLosses() {
        return this.losts;
    }
    
    public void setLosts(final int a1) {
        this.losts = a1;
    }
        
    public boolean hasEloChange() {
        return elo != lastQueuedElo;
    }

    public void markEloQueued() {
        lastQueuedElo = elo;
    }
    
    public boolean isInitialized() {
        return this.initialized;
    }
    
    public void finishLoading() {
        markEloQueued();
        initialized = true;
        scheduleInitialJoin();
    }

	public void clear() {
		this.losts = 0;
		this.wins = 0;
		this.kills = 0;
		this.deaths = 0;
		this.elo = STARTING_ELO;
	}

	public void setParticleEffect(String effect) {
		this.particleEffect = effect;
	}
	
	public String getParticleEffect() {
		return particleEffect;
	}
	
	public void setProjectileEffect(String effect) {
		this.projectileEffect = effect;
	}
	
	public String getProjectileEffect() {
		return projectileEffect;
	}

	public void setGlassColor(String glassC) {
		this.glassColor = glassC;
	}
	
	public String getGlassColor() {
		return this.glassColor;
	}
	
	public void setKillSound(String glassC) {
		this.killSound = glassC;
	}
	
	public String getKillSound() {
		return this.killSound;
	}

	public String getWinSound() {
		return this.winSound;
	}

	public String getPlayerName() {
		return playername;
	}

	public void setWinSound(String string) {
		this.winSound = string;
	}

	public void setTaunt(String string) {
		taunt = string;
	}
	
	public String getTaunt(){
		return taunt;
	}
	
	//Scoreboard Methods
	
	private static void getScoreboard(Player player) {
		Scoreboard scoreboard = scoreboards.get(player);
		if (scoreboard != null) {
            resetScoreboard(player);
        }
		ScoreboardManager manager = SkyWarsReloaded.get().getServer().getScoreboardManager();
		scoreboard = manager.getNewScoreboard();
        Objective objective = SkyWarsReloaded.getNMS().getNewObjective(scoreboard, "dummy", "info");
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        scoreboards.put(player, scoreboard);
		updateScoreboard(player);
	}
	
	public static void updateScoreboard(Player player) {
		Scoreboard scoreboard = scoreboards.get(player);
		if (scoreboard == null) {
			getScoreboard(player);
			scoreboard = scoreboards.get(player);
		}
		for (Objective objective: scoreboard.getObjectives()) {
        	if (objective != null) {
                objective.unregister();
            }
    	}

		Objective objective = SkyWarsReloaded.getNMS().getNewObjective(scoreboard, "dummy", "info");
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        String sb = "scoreboards.lobbyboard.line";
        ArrayList<String> scores = new ArrayList<>();
        for (int i = 1; i < 17; i++) {
        	if (i == 1) {
    	        String leaderboard = getScoreboardLine(sb + i, player);
    	        objective.setDisplayName(leaderboard);
    		} else {
    			String s = getScoreboardLine(sb + i, player);
    			while (scores.contains(s) && !s.equalsIgnoreCase("remove") ) {
    				s = s + " ";
    			}
    			scores.add(s);
    			if (!s.equalsIgnoreCase("remove")) {
        			Score score = objective.getScore(s);
    				score.setScore(17-i);
    			}
    		}
        }	
	}
		
	private static String getScoreboardLine(String lineNum, Player player) {
		PlayerStat ps = PlayerStat.getPlayerStats(player);
		String killdeath;
		String winloss;
		if (ps != null) {
            if (ps.getWins() == 0) {
                winloss = "0.00";
            } else {
                winloss = String.format("%1$,.2f", ((double)((double)ps.getWins()/(double)ps.getLosses())));
            }
            if (ps.getKills() == 0) {
                killdeath = "0.00";
            } else {
                killdeath = String.format("%1$,.2f", ((double)((double)ps.getKills()/(double)ps.getDeaths())));
            }

            return new Messaging.MessageFormatter()
                    .setVariable("elo", Integer.toString(ps.getElo()))
                    .setVariable("wins", Integer.toString(ps.getWins()))
                    .setVariable("losses", Integer.toString(ps.getLosses()))
                    .setVariable("kills", Integer.toString(ps.getKills()))
                    .setVariable("deaths",Integer.toString(ps.getDeaths()))
                    .setVariable("xp", Integer.toString(ps.getXp()))
                    .setVariable("killdeath", killdeath)
                    .setVariable("winloss", winloss)
                    .setVariable("balance", "" + getBalance(player))
                    .format(lineNum);
        }
        return "";
	}
	
	private static double getBalance(Player player) {
		if (SkyWarsReloaded.getCfg().economyEnabled()) {
			return VaultUtils.get().getBalance(player);
		}
		return 0;
	}
	
    private static void resetScoreboard(Player player) {
    	Scoreboard scoreboard = scoreboards.get(player);
    	for (Objective objective: scoreboard.getObjectives()) {
        	if (objective != null) {
                objective.unregister();
            }
    	}
    }

	private static Scoreboard getPlayerScoreboard(Player player) {
		return scoreboards.get(player);
	}

	public static void clearScoreboard(Player player) {
		scoreboards.remove(player);
	}

	public PermissionAttachment getPerms() {
		return perms;
	}
	
	public void addPerm(String perm, boolean save) {
		perms.setPermission(perm, true);
		if (save) {
			DataStorage.get().savePerms(this);
		}
	}

}
