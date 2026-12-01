package com.walrusone.skywarsreloaded.game;

import java.util.ArrayList;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.Inventory;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scoreboard.Scoreboard;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.managers.MatchManager;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import com.walrusone.skywarsreloaded.utilities.Tagged;
import com.walrusone.skywarsreloaded.utilities.PatrolUtils;
import com.walrusone.skywarsreloaded.utilities.Util;

public class PlayerData {
	    private static ArrayList<PlayerData> playerData;
	    private final UUID uuid;
	    private Player sessionPlayer;
	    private Scoreboard sb;
		private Tagged taggedBy;
		private Inventory inv;
		private double health;
		private int food;
		private float sat;
		private float xp;
		private boolean beingRestored;
		private boolean restoreOnRespawn;
	    
	    public PlayerData(final Player p) {
	    	if (SkyWarsReloaded.getCfg().debugEnabled()) {
	        	Util.get().logToFile(ChatColor.RED + "[skywars] " + ChatColor.YELLOW + "Creating " + p.getName() + "'s Datafile");
	    	}
	    	this.beingRestored = false;
	        this.uuid = p.getUniqueId();
	        this.sessionPlayer = p;
	        this.sb = p.getScoreboard();
	        this.health = p.getHealth();
	        this.food = p.getFoodLevel();
	        this.sat = p.getSaturation();
			if (!SkyWarsReloaded.getCfg().displayPlayerExeperience()) {
				xp = p.getExp();
			}
	        inv = Bukkit.createInventory(null, InventoryType.PLAYER, p.getName());
	        inv.setContents(p.getInventory().getContents());
	    	if (SkyWarsReloaded.getCfg().debugEnabled()) {
	    		Util.get().logToFile(ChatColor.RED + "[skywars] " + ChatColor.YELLOW + p.getName() + "'s Datafile has been created");
	    	}
	    }
	        
	    public static ArrayList<PlayerData> getPlayerData() {
	        return PlayerData.playerData;
	    }
	    
	    public static PlayerData getPlayerData(final UUID uuid) {
	        for (final PlayerData pData : getPlayerData()) {
	            if (pData.getUuid().toString().equals(uuid.toString())) {
	                return pData;
	            }
	        }
	        return null;
	    }
	    
		public void restore(boolean playerQuit) {
			restore(playerQuit, false);
		}

		public boolean isRestoreOnRespawn() {
			return restoreOnRespawn;
		}

		public void setRestoreOnRespawn(boolean restoreOnRespawn) {
			this.restoreOnRespawn = restoreOnRespawn;
		}

		public void restore(boolean playerQuit, boolean skipBungee) {
			if (!beingRestored) {
		        final Player player = this.getPlayer();
		        if (player == null || PatrolUtils.isPatrolling(player)) {
		            return;
		        }
		        if (player.isDead() || player.getHealth() <= 0) {
		            setRestoreOnRespawn(true);
		            return;
		        }
		        beingRestored = true;
		        
				if (SkyWarsReloaded.getCfg().debugEnabled()) {
		        	Util.get().logToFile(ChatColor.RED + "[skywars] " + ChatColor.YELLOW + "Restoring " + player.getName());
		    	}
		    	PlayerStat pStats = PlayerStat.getPlayerStats(player);
		        player.closeInventory();
		        player.setGameMode(GameMode.SURVIVAL);
		        if (SkyWarsReloaded.getCfg().displayPlayerExeperience()) {
		        	if (pStats != null) { Util.get().setPlayerExperience(player, pStats.getXp()); }
		        }
		        Util.get().clear(player);
		        player.getInventory().clear();
		        player.getInventory().setContents(inv.getContents());
		        SkyWarsReloaded.getNMS().setMaxHealth(player, 20);
		        if (health <= 0 || health > 20) {
					player.setHealth(20);
				} else {
					player.setHealth(health);
				}
		        player.setFoodLevel(food);
		        player.setSaturation(sat);
		        player.resetPlayerTime();
		        player.resetPlayerWeather();
		        player.setAllowFlight(false);
		        player.setFlying(false);
				if (!SkyWarsReloaded.getCfg().displayPlayerExeperience()) {
					player.setExp(xp);
				}
		        
		        player.setFireTicks(0);
		        player.setScoreboard(sb);
		        if (SkyWarsReloaded.getCfg().lobbyBoardEnabled() && !SkyWarsReloaded.getCfg().bungeeMode()) {
			        PlayerStat.updateScoreboard(player);
		        }
		        
		        final Location respawn = SkyWarsReloaded.getCfg().getSpawn();
		        if (respawn != null) {
		            if (playerQuit || skipBungee || !SkyWarsReloaded.get().isEnabled()) {
		                player.teleport(respawn, TeleportCause.END_PORTAL);
		            } else {
		                Bukkit.getScheduler().runTaskLater(SkyWarsReloaded.get(), () -> {
		                    if (canFinishRestore(player)) {
		                        player.teleport(respawn, TeleportCause.END_PORTAL);
		                    }
		                }, 2L);
		            }
		        }

		        
		    	if (SkyWarsReloaded.getCfg().debugEnabled()) {
		        	Util.get().logToFile(ChatColor.RED + "[skywars] " + ChatColor.YELLOW + "Finished restoring " + player.getName() + ". Teleporting to Spawn");
		    	}
				if (SkyWarsReloaded.get().isEnabled() && SkyWarsReloaded.getCfg().bungeeMode() && !skipBungee) {
					new BukkitRunnable() {
						@Override
						public void run() {
							if (canFinishRestore(player)) {
								SkyWarsReloaded.get().sendBungeeMsg(player, "Connect", SkyWarsReloaded.getCfg().getBungeeLobby());
							}
						}
					}.runTaskLater(SkyWarsReloaded.get(), 5);
				}
			}
	    }
	    
	    private boolean canFinishRestore(Player capturedPlayer) {
	        MatchManager matches = MatchManager.get();
	        return getPlayer() == capturedPlayer && capturedPlayer.isOnline() && !PatrolUtils.isPatrolling(capturedPlayer)
	                && PlayerData.getPlayerData(uuid) == null && matches.getPlayerMap(capturedPlayer) == null
	                && !matches.isSpectating(capturedPlayer);
	    }

	    public boolean reattachPlayer(Player replacement) {
	        if (!isRestoreOnRespawn() || !replacement.isOnline()
	                || !uuid.equals(replacement.getUniqueId()) || Bukkit.getPlayer(uuid) != replacement) {
	            return false;
	        }
	        sessionPlayer = replacement;
	        return true;
	    }

	    public Player getPlayer() {
	        return Bukkit.getPlayer(uuid) == sessionPlayer ? sessionPlayer : null;
	    }
	    
	    public UUID getUuid() {
	        return this.uuid;
	    }
	        
	    static {
	        PlayerData.playerData = new ArrayList<>();
	    }

	    public void setTaggedBy(Player player) {
			taggedBy = new Tagged(player, System.currentTimeMillis(), false);
		}
	
	public void setTaggedBy(Player player, boolean isProjectile) {
		taggedBy = new Tagged(player, System.currentTimeMillis(), isProjectile);
	}
		
		public Tagged getTaggedBy() {
			return taggedBy;
		}
	}
