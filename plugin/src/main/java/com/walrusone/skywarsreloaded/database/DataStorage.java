package com.walrusone.skywarsreloaded.database;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitRunnable;

import com.walrusone.skywarsreloaded.enums.LeaderType;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import com.walrusone.skywarsreloaded.SkyWarsReloaded;

public class DataStorage {

	private static DataStorage instance;

	private final ConcurrentHashMap<UUID, PendingWrite> dirtyQueue = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<UUID, Boolean> loadRetryScheduled = new ConcurrentHashMap<>();
	private final AtomicBoolean retryScheduled = new AtomicBoolean();
	private final ExecutorService flushExecutor = Executors.newSingleThreadExecutor(new ThreadFactory() {
		@Override
		public Thread newThread(Runnable task) {
			Thread thread = new Thread(task, "SkyWarsRel-Stats-Writer");
			thread.setDaemon(true);
			return thread;
		}
	});
	private final File pendingWritesFile;

	static class PendingWrite {
		UUID uuid;
		String playerName;
		int wins;
		int losses;
		int kills;
		int deaths;
		int elo;
		int xp;
		int runcount;
		String pareffect;
		String proeffect;
		String glasscolor;
		String killsound;
		String winsound;
		String taunt;
		boolean initialized;
	}

	private DataStorage() {
		pendingWritesFile = new File(SkyWarsReloaded.get().getDataFolder(), "pending_sql_stats.yml");
		if (SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled")) {
			loadPendingWrites();
		}
	}
	
    public static DataStorage get() {
        if (DataStorage.instance == null) {
            DataStorage.instance = new DataStorage();
        }
        return DataStorage.instance;
    }

	public void flushQueue() {
		if (dirtyQueue.isEmpty() || !SkyWarsReloaded.get().serverLoaded()
				|| !SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled")) {
			return;
		}
		flushExecutor.execute(new Runnable() {
			@Override
			public void run() {
				flushPendingWrites();
			}
		});
	}

	public void loadUninitializedStats() {
		for (PlayerStat playerStat : PlayerStat.getPlayers()) {
			if (playerStat != null && !playerStat.isInitialized()) {
				loadStats(playerStat);
			}
		}
	}

	public boolean flushQueueAndWait(long timeout, TimeUnit unit) {
		if (!SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled")) {
			return true;
		}
		Future<?> flush = flushExecutor.submit(new Runnable() {
			@Override
			public void run() {
				flushPendingWrites();
			}
		});
		try {
			flush.get(timeout, unit);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		} catch (ExecutionException e) {
			SkyWarsReloaded.get().getLogger().severe("Failed to flush player stats before database shutdown: " + e.getCause());
			return false;
		} catch (TimeoutException e) {
			SkyWarsReloaded.get().getLogger().warning("Timed out while flushing player stats; " + dirtyQueue.size() + " player record(s) remain queued");
			return false;
		}
		if (!dirtyQueue.isEmpty()) {
			SkyWarsReloaded.get().getLogger().warning("Could not persist " + dirtyQueue.size() + " player record(s); they remain queued");
		}
		return dirtyQueue.isEmpty();
	}

	public boolean awaitWriterIdle(long timeout, TimeUnit unit) {
		Future<?> barrier = flushExecutor.submit(new Runnable() {
			@Override
			public void run() {
			}
		});
		try {
			barrier.get(timeout, unit);
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		} catch (ExecutionException e) {
			SkyWarsReloaded.get().getLogger().severe("Stats writer failed before database shutdown: " + e.getCause());
			return false;
		} catch (TimeoutException e) {
			SkyWarsReloaded.get().getLogger().severe("Stats writer is still using the database; leaving the pool open during shutdown");
			return false;
		}
	}

	private void flushPendingWrites() {
		if (dirtyQueue.isEmpty()) {
			deletePendingWritesFile();
			return;
		}
		Database database = SkyWarsReloaded.getDb();
		if (database == null) {
			SkyWarsReloaded.get().getLogger().warning("Database not ready, keeping " + dirtyQueue.size() + " queued player record(s)");
			scheduleFlushRetry();
			return;
		}
		String query = "INSERT INTO `sw_player` (`uuid`, `player_name`, `wins`, `losses`, `kills`, `deaths`, `elo`, `xp`, `runcount`, `pareffect`, `proeffect`, `glasscolor`, `killsound`, `winsound`, `taunt`) " +
				"VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE `player_name` = VALUES(`player_name`), `wins` = VALUES(`wins`), " +
				"`losses` = VALUES(`losses`), `kills` = VALUES(`kills`), `deaths` = VALUES(`deaths`), `elo` = VALUES(`elo`), `xp` = VALUES(`xp`), " +
				"`runcount` = VALUES(`runcount`), `pareffect` = VALUES(`pareffect`), `proeffect` = VALUES(`proeffect`), `glasscolor` = VALUES(`glasscolor`), " +
				"`killsound` = VALUES(`killsound`), `winsound` = VALUES(`winsound`), `taunt` = VALUES(`taunt`);";
		try (Connection connection = database.getConnection();
				PreparedStatement preparedStatement = connection.prepareStatement(query)) {
			for (Map.Entry<UUID, PendingWrite> entry : new ArrayList<>(dirtyQueue.entrySet())) {
				PendingWrite write = entry.getValue();
				if (write == null || !write.initialized) {
					dirtyQueue.remove(entry.getKey(), write);
					continue;
				}
				try {
				preparedStatement.setString(1, write.uuid.toString());
				preparedStatement.setString(2, write.playerName);
				preparedStatement.setInt(3, write.wins);
				preparedStatement.setInt(4, write.losses);
				preparedStatement.setInt(5, write.kills);
				preparedStatement.setInt(6, write.deaths);
				preparedStatement.setInt(7, write.elo);
				preparedStatement.setInt(8, write.xp);
				preparedStatement.setInt(9, write.runcount);
				preparedStatement.setString(10, write.pareffect);
				preparedStatement.setString(11, write.proeffect);
				preparedStatement.setString(12, write.glasscolor);
				preparedStatement.setString(13, write.killsound);
				preparedStatement.setString(14, write.winsound);
				preparedStatement.setString(15, write.taunt);
				preparedStatement.executeUpdate();
					dirtyQueue.remove(entry.getKey(), write);
				} catch (SQLException sqlException) {
					SkyWarsReloaded.get().getLogger().warning("flushQueue failed for " + entry.getKey() + ": " + sqlException.getMessage());
				}
			}
		} catch (SQLException sqlException) {
			SkyWarsReloaded.get().getLogger().warning("Could not open database connection while flushing player stats: " + sqlException.getMessage());
		}
		if (!dirtyQueue.isEmpty()) {
			scheduleFlushRetry();
		} else {
			deletePendingWritesFile();
		}
	}

	private void loadPendingWrites() {
		if (!pendingWritesFile.isFile()) {
			return;
		}
		FileConfiguration configuration = YamlConfiguration.loadConfiguration(pendingWritesFile);
		for (String key : configuration.getKeys(false)) {
			try {
				UUID uuid = UUID.fromString(key);
				PendingWrite write = new PendingWrite();
				String path = key + ".";
				write.uuid = uuid;
				write.playerName = configuration.getString(path + "player_name", "");
				write.wins = configuration.getInt(path + "wins");
				write.losses = configuration.getInt(path + "losses");
				write.kills = configuration.getInt(path + "kills");
				write.deaths = configuration.getInt(path + "deaths");
				write.elo = configuration.getInt(path + "elo", 1500);
				write.xp = configuration.getInt(path + "xp");
				write.runcount = configuration.getInt(path + "runcount");
				write.pareffect = configuration.getString(path + "pareffect", "none");
				write.proeffect = configuration.getString(path + "proeffect", "none");
				write.glasscolor = configuration.getString(path + "glasscolor", "none");
				write.killsound = configuration.getString(path + "killsound", "none");
				write.winsound = configuration.getString(path + "winsound", "none");
				write.taunt = configuration.getString(path + "taunt", "none");
				write.initialized = true;
				dirtyQueue.put(uuid, write);
			} catch (IllegalArgumentException exception) {
				SkyWarsReloaded.get().getLogger().warning("Ignoring invalid UUID in pending SQL stats file: " + key);
			}
		}
		if (!dirtyQueue.isEmpty()) {
			SkyWarsReloaded.get().getLogger().warning("Loaded " + dirtyQueue.size() + " pending SQL player record(s) from disk");
		}
	}

	public void persistPendingWrites() {
		if (dirtyQueue.isEmpty()) {
			deletePendingWritesFile();
			return;
		}
		FileConfiguration configuration = new YamlConfiguration();
		for (Map.Entry<UUID, PendingWrite> entry : dirtyQueue.entrySet()) {
			PendingWrite write = entry.getValue();
			if (write == null || !write.initialized) {
				continue;
			}
			String path = entry.getKey().toString() + ".";
			configuration.set(path + "player_name", write.playerName);
			configuration.set(path + "wins", write.wins);
			configuration.set(path + "losses", write.losses);
			configuration.set(path + "kills", write.kills);
			configuration.set(path + "deaths", write.deaths);
			configuration.set(path + "elo", write.elo);
			configuration.set(path + "xp", write.xp);
			configuration.set(path + "runcount", write.runcount);
			configuration.set(path + "pareffect", write.pareffect);
			configuration.set(path + "proeffect", write.proeffect);
			configuration.set(path + "glasscolor", write.glasscolor);
			configuration.set(path + "killsound", write.killsound);
			configuration.set(path + "winsound", write.winsound);
			configuration.set(path + "taunt", write.taunt);
		}
		try {
			File parent = pendingWritesFile.getParentFile();
			if (parent != null && !parent.exists() && !parent.mkdirs()) {
				throw new IOException("Could not create plugin data folder");
			}
			File temporaryFile = new File(pendingWritesFile.getParentFile(), pendingWritesFile.getName() + ".tmp");
			configuration.save(temporaryFile);
			try {
				Files.move(temporaryFile.toPath(), pendingWritesFile.toPath(), StandardCopyOption.REPLACE_EXISTING,
						StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException ignored) {
				Files.move(temporaryFile.toPath(), pendingWritesFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
			}
			SkyWarsReloaded.get().getLogger().warning("Persisted " + dirtyQueue.size() + " pending SQL player record(s) to " + pendingWritesFile.getName());
		} catch (IOException exception) {
			SkyWarsReloaded.get().getLogger().severe("Could not persist pending SQL player records: " + exception.getMessage());
		}
	}

	private void deletePendingWritesFile() {
		if (pendingWritesFile.exists() && !pendingWritesFile.delete()) {
			SkyWarsReloaded.get().getLogger().warning("Could not remove persisted pending SQL stats file");
		}
	}

	private void scheduleFlushRetry() {
		final SkyWarsReloaded plugin = SkyWarsReloaded.get();
		if (dirtyQueue.isEmpty() || !plugin.serverLoaded() || !retryScheduled.compareAndSet(false, true)) {
			return;
		}
		new BukkitRunnable() {
			@Override
			public void run() {
				retryScheduled.set(false);
				flushQueue();
			}
		}.runTaskLaterAsynchronously(plugin, 100L);
	}

	private void scheduleStatsLoadRetry(final PlayerStat pData) {
		final SkyWarsReloaded plugin = SkyWarsReloaded.get();
		final UUID uuid;
		try {
			uuid = UUID.fromString(pData.getId());
		} catch (IllegalArgumentException ignored) {
			return;
		}
		if (!plugin.serverLoaded() || pData.isInitialized() || loadRetryScheduled.putIfAbsent(uuid, Boolean.TRUE) != null) {
			return;
		}
		new BukkitRunnable() {
			@Override
			public void run() {
				loadRetryScheduled.remove(uuid);
				if (plugin.serverLoaded() && !pData.isInitialized()
						&& PlayerStat.getPlayerStats(pData.getId()) == pData) {
					loadStats(pData);
				}
			}
		}.runTaskLater(plugin, 100L);
	}
    
	public void saveStats(final PlayerStat pData) {
		boolean sqlEnabled = SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled");
		if (sqlEnabled) {
			if (!Bukkit.isPrimaryThread()) {
				new BukkitRunnable() {
					@Override
					public void run() {
						saveStats(pData);
					}
				}.runTask(SkyWarsReloaded.get());
				return;
			}
			try {
				PendingWrite snapshot = new PendingWrite();
				snapshot.uuid = UUID.fromString(pData.getId());
				snapshot.playerName = pData.getPlayerName();
				snapshot.wins = pData.getWins();
				snapshot.losses = pData.getLosses();
				snapshot.kills = pData.getKills();
				snapshot.deaths = pData.getDeaths();
				snapshot.elo = pData.getElo();
				snapshot.xp = pData.getXp();
				snapshot.runcount = pData.getRunCount();
				snapshot.pareffect = pData.getParticleEffect();
				snapshot.proeffect = pData.getProjectileEffect();
				snapshot.glasscolor = pData.getGlassColor();
				snapshot.killsound = pData.getKillSound();
				snapshot.winsound = pData.getWinSound();
				snapshot.taunt = pData.getTaunt();
				snapshot.initialized = pData.isInitialized();
				if (!snapshot.initialized) {
					return;
				}
				dirtyQueue.put(snapshot.uuid, snapshot);
				flushQueue();
			} catch (final IllegalArgumentException ignored) {
			}
		}
		if (!sqlEnabled) {
			try {
	            File dataDirectory = SkyWarsReloaded.get().getDataFolder();
	            File playerDataDirectory = new File(dataDirectory, "player_data");

	            if (!playerDataDirectory.exists() && !playerDataDirectory.mkdirs()) {
	            	return;
	            }

	            File playerFile = new File(playerDataDirectory, pData.getId() + ".yml");
	            if (!playerFile.exists() && !playerFile.createNewFile()) {
	            	SkyWarsReloaded.get().getLogger().info("Failed to create playerfile for: " + pData.getId());
	            	return;
	            }

	            copyDefaults(playerFile);
	            FileConfiguration fc = YamlConfiguration.loadConfiguration(playerFile);
	            fc.set("uuid", pData.getId());
	            fc.set("wins", pData.getWins());
	            fc.set("losses", pData.getLosses());
	            fc.set("kills", pData.getKills());
	            fc.set("deaths", pData.getDeaths());
	            fc.set("elo", pData.getElo());
	            fc.set("xp", pData.getXp());
	            fc.set("runcount", pData.getRunCount());
	            fc.set("pareffect", pData.getParticleEffect());
	            fc.set("proeffect", pData.getProjectileEffect());
	            fc.set("glasscolor", pData.getGlassColor());
	            fc.set("killsound", pData.getKillSound());
	            fc.set("winsound", pData.getWinSound());
	            fc.set("taunt", pData.getTaunt());
	            fc.save(playerFile);
	            
	        } catch (IOException ioException) {
	            System.out.println("Failed to load faction " + pData.getId() + ": " + ioException.getMessage());
	        }
		}
    }

	
	public void loadStats(final PlayerStat pData) {
		if (SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled")) {
			flushExecutor.execute(new Runnable() {
				@Override
				public void run() {
					loadSqlStats(pData);
				}
			});
			return;
		}

		new BukkitRunnable() {
			@Override
			public void run() {
				try {
					File dataDirectory = SkyWarsReloaded.get().getDataFolder();
					File playerDataDirectory = new File(dataDirectory, "player_data");

					if (!playerDataDirectory.exists() && !playerDataDirectory.mkdirs()) {
						SkyWarsReloaded.get().getLogger().info("Encountered an error while creating data directory!");
					}

					File playerFile = new File(playerDataDirectory, pData.getId() + ".yml");
					if (!playerFile.exists() && !playerFile.createNewFile()) {
						SkyWarsReloaded.get().getLogger().info("Something strange is happening while saving!");
					}

					copyDefaults(playerFile);
					FileConfiguration fc = YamlConfiguration.loadConfiguration(playerFile);
					pData.setWins(fc.getInt("wins"));
					pData.setLosts(fc.getInt("losses"));
					pData.setKills(fc.getInt("kills"));
					pData.setDeaths(fc.getInt("deaths"));
					pData.setElo(fc.getInt("elo"));
					pData.setXp(fc.getInt("xp"));
					pData.setRunCount(fc.getInt("runcount"));
					pData.setParticleEffect(fc.getString("pareffect"));
					pData.setProjectileEffect(fc.getString("proeffect"));
					pData.setGlassColor(fc.getString("glasscolor"));
					pData.setKillSound(fc.getString("killsound"));
					pData.setWinSound(fc.getString("winsound"));
					pData.setTaunt(fc.getString("taunt"));
				} catch (IOException ioException) {
					SkyWarsReloaded.get().getLogger().warning("Failed to load player " + pData.getId() + ": " + ioException.getMessage());
				}
				pData.setInitialized(true);
			}
		}.runTaskAsynchronously(SkyWarsReloaded.get());
	}

	private void loadSqlStats(PlayerStat pData) {
		if (PlayerStat.getPlayerStats(pData.getId()) != pData || pData.isInitialized()) {
			return;
		}

		final UUID uuid;
		try {
			uuid = UUID.fromString(pData.getId());
		} catch (IllegalArgumentException ignored) {
			return;
		}

		PendingWrite queuedWrite = dirtyQueue.get(uuid);
		if (queuedWrite != null) {
			applyPendingWrite(pData, queuedWrite);
			pData.setInitialized(true);
			return;
		}

		Database database = SkyWarsReloaded.getDb();
		if (database == null || database.checkConnection()) {
			scheduleStatsLoadRetry(pData);
			return;
		}

		boolean loaded = false;
		try {
			if (!database.doesPlayerExist(pData.getId())) {
				database.createNewPlayer(pData.getId(), pData.getPlayerName());
				pData.setWins(0);
				pData.setLosts(0);
				pData.setKills(0);
				pData.setDeaths(0);
				pData.setElo(1500);
				pData.setXp(0);
				pData.setRunCount(0);
				pData.setParticleEffect("none");
				pData.setProjectileEffect("none");
				pData.setGlassColor("none");
				pData.setKillSound("none");
				pData.setWinSound("none");
				pData.setTaunt("none");
				loaded = true;
			} else {
				String query = "SELECT `wins`, `losses`, `kills`, `deaths`, `elo`, `xp`, `runcount`, `pareffect`, `proeffect`, `glasscolor`, `killsound`, `winsound`, `taunt` " +
						"FROM `sw_player` WHERE `uuid` = ? LIMIT 1;";
				try (Connection connection = database.getConnection();
					PreparedStatement preparedStatement = connection.prepareStatement(query)) {
					preparedStatement.setString(1, pData.getId());
					try (ResultSet resultSet = preparedStatement.executeQuery()) {
						if (resultSet.next()) {
							pData.setWins(resultSet.getInt("wins"));
							pData.setLosts(resultSet.getInt("losses"));
							pData.setKills(resultSet.getInt("kills"));
							pData.setDeaths(resultSet.getInt("deaths"));
							pData.setElo(resultSet.getInt("elo"));
							pData.setXp(resultSet.getInt("xp"));
							pData.setRunCount(resultSet.getInt("runcount"));
							pData.setParticleEffect(resultSet.getString("pareffect"));
							pData.setProjectileEffect(resultSet.getString("proeffect"));
							pData.setGlassColor(resultSet.getString("glasscolor"));
							pData.setKillSound(resultSet.getString("killsound"));
							pData.setWinSound(resultSet.getString("winsound"));
							pData.setTaunt(resultSet.getString("taunt"));
							loaded = true;
						}
					}
				}
			}
		} catch (SQLException sqlException) {
			SkyWarsReloaded.get().getLogger().warning("Failed to load stats for " + pData.getPlayerName() + ": " + sqlException.getMessage());
		}

		queuedWrite = dirtyQueue.get(uuid);
		if (queuedWrite != null) {
			applyPendingWrite(pData, queuedWrite);
			loaded = true;
		}
		if (loaded) {
			pData.setInitialized(true);
		} else {
			scheduleStatsLoadRetry(pData);
		}
	}

	private void applyPendingWrite(PlayerStat pData, PendingWrite write) {
		pData.setWins(write.wins);
		pData.setLosts(write.losses);
		pData.setKills(write.kills);
		pData.setDeaths(write.deaths);
		pData.setElo(write.elo);
		pData.setXp(write.xp);
		pData.setRunCount(write.runcount);
		pData.setParticleEffect(write.pareffect);
		pData.setProjectileEffect(write.proeffect);
		pData.setGlassColor(write.glasscolor);
		pData.setKillSound(write.killsound);
		pData.setWinSound(write.winsound);
		pData.setTaunt(write.taunt);
	}
	
	private void copyDefaults(File playerFile) {
        FileConfiguration playerConfig = YamlConfiguration.loadConfiguration(playerFile);
		Reader defConfigStream = new InputStreamReader(SkyWarsReloaded.get().getResource("playerFile.yml"));
		YamlConfiguration defConfig = YamlConfiguration.loadConfiguration(defConfigStream);
		playerConfig.options().copyDefaults(true);
		playerConfig.setDefaults(defConfig);
		try {
			playerConfig.save(playerFile);
		} catch (IOException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
	}

	@SuppressWarnings("ResultOfMethodCallIgnored")
	public void removePlayerData(String uuid) {
		boolean sqlEnabled = SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled");
		if (!sqlEnabled) {
			try {
	            File dataDirectory = SkyWarsReloaded.get().getDataFolder();
	            File playerDataDirectory = new File(dataDirectory, "player_data");

	            if (!playerDataDirectory.exists() && !playerDataDirectory.mkdirs()) {
					SkyWarsReloaded.get().getLogger().info("Failed to create data directory");
	            }

	            File playerFile = new File(playerDataDirectory, uuid + ".yml");
	            if (!playerFile.exists() && !playerFile.createNewFile()) {
	            	SkyWarsReloaded.get().getLogger().info("Failed to create playerfile for: " + uuid);
	            }
	            playerFile.delete();            
	        } catch (IOException ioException) {
	            System.out.println("Failed to load faction " + uuid + ": " + ioException.getMessage());
	        }
		} else {
            Database database = SkyWarsReloaded.getDb();
            if (database == null) {
                return;
            }

            if (database.checkConnection()) {
                return;
            }

            String query = "DELETE FROM `sw_player` WHERE `uuid` = ?;";

            try (Connection connection = database.getConnection();
                    PreparedStatement preparedStatement = connection.prepareStatement(query)) {
                 preparedStatement.setString(1, uuid);
                 preparedStatement.executeUpdate();

            } catch (final SQLException sqlException) {
                sqlException.printStackTrace();

            }
		}
	}
	
	public void updateTop(LeaderType type, int size) {
		new BukkitRunnable() {

			@Override
			public void run() {
				boolean sqlEnabled = SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled");
				if (sqlEnabled) {
		            Database database = SkyWarsReloaded.getDb();
		            if (database == null) {
		                return;
		            }

		            if (database.checkConnection()) {
		                return;
		            }

		            String query = "SELECT `uuid`, `wins`, `losses`, `kills`, `deaths`, `elo`, `xp` FROM `sw_player` GROUP BY `uuid` " +
								"ORDER BY `" + type.toString().toLowerCase() + "` DESC LIMIT " + size + ";";
		                
		            try (Connection connection = database.getConnection();
		                    PreparedStatement preparedStatement = connection.prepareStatement(query);
		                    ResultSet resultSet = preparedStatement.executeQuery()) {
		                SkyWarsReloaded.getLB().resetLeader(type);
		                while (resultSet.next()) {
		                	SkyWarsReloaded.getLB().addLeader(type, resultSet.getString(1), Bukkit.getOfflinePlayer(UUID.fromString(resultSet.getString(1))).getName(), resultSet.getInt(2), resultSet.getInt(3), resultSet.getInt(4), resultSet.getInt(5), resultSet.getInt(6), resultSet.getInt(7));
		                }
		                
		            } catch (final SQLException sqlException) {
		                sqlException.printStackTrace();

		            }
				} else {
					File dataDirectory = SkyWarsReloaded.get().getDataFolder();
			        File playerDirectory = new File(dataDirectory, "player_data");

			        if (!playerDirectory.exists()) {
			            if (!playerDirectory.mkdirs())  {
			                return;
			            }
			        }

			        File[] playerFiles = playerDirectory.listFiles();
			        if (playerFiles == null) {
			            return;
			        }

			        SkyWarsReloaded.getLB().resetLeader(type);
			        for (File playerFile : playerFiles) {
			            if (!playerFile.getName().endsWith(".yml")) {
			                continue;
			            }

			            FileConfiguration fc = YamlConfiguration.loadConfiguration(playerFile);
			            String uuid = playerFile.getName().replace(".yml", "");
		                SkyWarsReloaded.getLB().addLeader(type, uuid, Bukkit.getOfflinePlayer(UUID.fromString(uuid)).getName(), fc.getInt("wins"), fc.getInt("losses"), fc.getInt("kills"), fc.getInt("deaths"), fc.getInt("elo"), fc.getInt("xp"));           
			        }
				}
				SkyWarsReloaded.getLB().finishedLoading(type);
			}
		}.runTaskLaterAsynchronously(SkyWarsReloaded.get(), 10L);
	}

	public void loadperms(PlayerStat playerStat) {
		new BukkitRunnable() {
			@Override
			public void run() {
				if (!SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled")) {
					try {
	    	            File dataDirectory = SkyWarsReloaded.get().getDataFolder();
	    	            File playerDataDirectory = new File(dataDirectory, "player_data");

	    	            if (!playerDataDirectory.exists() && !playerDataDirectory.mkdirs()) {
	    	                System.out.println("Failed to load player " + playerStat.getPlayerName() + ": Could not create player_data directory.");
	    	                return;
	    	            }

	    	            File playerFile = new File(playerDataDirectory, playerStat.getId() + ".yml");
	    	            if (!playerFile.exists() && !playerFile.createNewFile()) {
	    	                System.out.println("Failed to load player " + playerStat.getPlayerName() + ": Could not create player file.");
	    	                return;
	    	            }
	    	            copyDefaults(playerFile);
	    	            FileConfiguration fc = YamlConfiguration.loadConfiguration(playerFile);
	    	            
	    	            List<String> perms = fc.getStringList("permissions");
	    	            for (String perm: perms) {
	    	            	playerStat.addPerm(perm, false);
	    	            }	    	            
					} catch (IOException ioException) {
	    	            System.out.println("Failed to load player " + playerStat.getPlayerName() + ": " + ioException.getMessage());
					}
				} else {
					Database database = SkyWarsReloaded.getDb();
	                if (database == null) {
	                    return;
	                }
	                if (database.checkConnection()) {
	                    return;
	                }
	                String query= "SELECT `permissions` FROM `sw_permissions` WHERE `uuid` = ?;";

	                try (Connection connection = database.getConnection();
	                        PreparedStatement preparedStatement = connection.prepareStatement(query)) {
	                    preparedStatement.setString(1, playerStat.getId());
	                    ResultSet resultSet = preparedStatement.executeQuery();
	                    
	                    while (resultSet != null && resultSet.next()) {
	                    	playerStat.addPerm(resultSet.getString("permissions"), false);
	                    }
	                } catch (final SQLException sqlException) {
	                    sqlException.printStackTrace();

	                }
				}
			}
				
		}.runTaskAsynchronously(SkyWarsReloaded.get());
	}
	
	public void savePerms(PlayerStat playerStat) {
		new BukkitRunnable() {
			@Override
			public void run() {
				if (!SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled")) {
					try {
						File dataDirectory = SkyWarsReloaded.get().getDataFolder();
	    	            File playerDataDirectory = new File(dataDirectory, "player_data");

	    	            if (!playerDataDirectory.exists() && !playerDataDirectory.mkdirs()) {
	    	                System.out.println("Failed to load player " + playerStat.getPlayerName() + ": Could not create player_data directory.");
	    	                return;
	    	            }

	    	            File playerFile = new File(playerDataDirectory, playerStat.getId() + ".yml");
	    	            if (!playerFile.exists() && !playerFile.createNewFile()) {
	    	                System.out.println("Failed to load player " + playerStat.getPlayerName() + ": Could not create player file.");
	    	                return;
	    	            }
	    	            copyDefaults(playerFile);
	    	            FileConfiguration fc = YamlConfiguration.loadConfiguration(playerFile);
	    	            
	    	            List<String> perms = new ArrayList<>(playerStat.getPerms().getPermissions().keySet());
	    	            fc.set("permissions", perms);
	    	            fc.save(playerFile);
	    	            
					} catch (IOException ioException) {
	    	            System.out.println("Failed to load player " + playerStat.getPlayerName() + ": " + ioException.getMessage());
					}    	            
				} else {
					if (playerStat.getPerms().getPermissions().size() > 0) {
						Database database = SkyWarsReloaded.getDb();
		                if (database == null) {
		                    return;
		                }
		                if (database.checkConnection()) {
		                    return;
		                }
			            String query = "INSERT INTO `sw_permissions` (`uuid`, `playername`, `permissions`) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE " +
					"`uuid`=`uuid`, `playername`=`playername`, `permissions`=`permissions` ";
			            try (Connection connection = database.getConnection()) {
			            	if (playerStat.getPerms().getPermissions().size() >= 1) {
			                	for (String perm: playerStat.getPerms().getPermissions().keySet()) {
			                	    try (PreparedStatement preparedStatement = connection.prepareStatement(query)) {
			                        preparedStatement.setString(1, playerStat.getId());
			                        preparedStatement.setString(2, playerStat.getPlayerName());
			                        preparedStatement.setString(3, perm);
			                        preparedStatement.executeUpdate();
			                	    }
			                	}
			            	}
			            } catch (final SQLException sqlException) {
			                sqlException.printStackTrace();
			            }
					}
				}
			}
		}.runTaskAsynchronously(SkyWarsReloaded.get());
	}
	
	
}
