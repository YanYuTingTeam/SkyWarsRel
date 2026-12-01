package com.walrusone.skywarsreloaded.database;

import java.io.File;
import java.io.IOException;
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
import java.util.Objects;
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
import java.util.function.Consumer;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.scheduler.BukkitRunnable;

import com.walrusone.skywarsreloaded.enums.LeaderType;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import com.walrusone.skywarsreloaded.SkyWarsReloaded;

public class DataStorage {

	private static DataStorage instance;

	private final ConcurrentHashMap<UUID, PendingWrite> dirtyQueue = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<UUID, PendingWrite> yamlQueue = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<PlayerStat, Long> loadsInProgress = new ConcurrentHashMap<>();
	private final AtomicBoolean flushQueued = new AtomicBoolean();
	private final AtomicBoolean retryScheduled = new AtomicBoolean();
	private volatile long loadRevision;
	private final ExecutorService flushExecutor = Executors.newSingleThreadExecutor(new ThreadFactory() {
		@Override
		public Thread newThread(Runnable task) {
			Thread thread = new Thread(task, "SkyWarsRel-Stats-Writer");
			thread.setDaemon(true);
			return thread;
		}
	});
	private final File pendingWritesFile;
	private final Object pendingWritesLock = new Object();
	private boolean canWritePendingFile = true;

	static final class RatingWrite {
		private final int value;
		private volatile boolean committed;

		RatingWrite(int value) {
			this.value = value;
		}
	}

	static class PendingWrite {
		UUID uuid;
		String playerName;
		int wins;
		int losses;
		int kills;
		int deaths;
		Integer elo;
		RatingWrite ratingWrite;
		int xp;
		int runcount;
		String pareffect;
		String proeffect;
		String glasscolor;
		String killsound;
		String winsound;
		String taunt;

		Integer pendingElo() {
			if (ratingWrite == null || ratingWrite.committed) {
				return null;
			}
			return ratingWrite.value;
		}
	}

	private DataStorage() {
		pendingWritesFile = new File(SkyWarsReloaded.get().getDataFolder(), "pending_sql_stats.yml");
		if (SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled")) {
			loadPendingWrites();
		}
	}
	
    public static synchronized DataStorage get() {
        if (DataStorage.instance == null) {
            DataStorage.instance = new DataStorage();
        }
        return DataStorage.instance;
    }

	public void flushQueue() {
		boolean sqlEnabled = SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled");
		if (!hasPendingWrites(sqlEnabled) || !SkyWarsReloaded.get().serverLoaded()
				|| !flushQueued.compareAndSet(false, true)) {
			return;
		}
		flushExecutor.execute(new Runnable() {
			@Override
			public void run() {
				flushQueued.set(false);
				flushWrites(sqlEnabled);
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
		boolean sqlEnabled = SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled");
		Future<?> flush = flushExecutor.submit(new Runnable() {
			@Override
			public void run() {
				flushWrites(sqlEnabled);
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
			SkyWarsReloaded.get().getLogger().warning("Timed out while flushing player stats; "
					+ (dirtyQueue.size() + yamlQueue.size()) + " player record(s) remain queued");
			return false;
		}
		if (hasPendingWrites(sqlEnabled)) {
			SkyWarsReloaded.get().getLogger().warning("Some player records could not be saved and remain queued");
		}
		return !hasPendingWrites(sqlEnabled);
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

	public void stopWriter() {
		flushExecutor.shutdown();
	}

	public void invalidateScheduledLoads() {
		loadRevision++;
		loadsInProgress.clear();
		retryScheduled.set(false);
	}

	private boolean hasPendingWrites(boolean sqlEnabled) {
		return !yamlQueue.isEmpty() || (sqlEnabled && !dirtyQueue.isEmpty());
	}

	private void flushWrites(boolean sqlEnabled) {
		if (sqlEnabled) {
			flushPendingWrites();
		}
		for (Map.Entry<UUID, PendingWrite> entry : new ArrayList<>(yamlQueue.entrySet())) {
			if (saveYamlStats(entry.getValue())) {
				yamlQueue.remove(entry.getKey(), entry.getValue());
			}
		}
		if (hasPendingWrites(sqlEnabled)) {
			scheduleFlushRetry();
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
			persistPendingWrites();
			return;
		}
		String query = "INSERT INTO `sw_player` (`uuid`, `player_name`, `wins`, `losses`, `kills`, `deaths`, `elo`, `xp`, `runcount`, `pareffect`, `proeffect`, `glasscolor`, `killsound`, `winsound`, `taunt`) " +
				"VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE `player_name` = VALUES(`player_name`), `wins` = VALUES(`wins`), " +
				"`losses` = VALUES(`losses`), `kills` = VALUES(`kills`), `deaths` = VALUES(`deaths`), `elo` = IF(?, VALUES(`elo`), `elo`), `xp` = VALUES(`xp`), " +
				"`runcount` = VALUES(`runcount`), `pareffect` = VALUES(`pareffect`), `proeffect` = VALUES(`proeffect`), `glasscolor` = VALUES(`glasscolor`), " +
				"`killsound` = VALUES(`killsound`), `winsound` = VALUES(`winsound`), `taunt` = VALUES(`taunt`);";
		try (Connection connection = database.getConnection();
				PreparedStatement preparedStatement = connection.prepareStatement(query)) {
			for (Map.Entry<UUID, PendingWrite> entry : new ArrayList<>(dirtyQueue.entrySet())) {
				PendingWrite write = entry.getValue();
				try {
					writeSqlStats(preparedStatement, write);
					dirtyQueue.remove(entry.getKey(), write);
				} catch (SQLException sqlException) {
					SkyWarsReloaded.get().getLogger().warning("flushQueue failed for " + entry.getKey() + ": " + sqlException.getMessage());
				}
			}
		} catch (SQLException sqlException) {
			SkyWarsReloaded.get().getLogger().warning("Could not open database connection while flushing player stats: " + sqlException.getMessage());
		}
		if (!dirtyQueue.isEmpty()) {
			persistPendingWrites();
		} else {
			deletePendingWritesFile();
		}
	}

	static void writeSqlStats(PreparedStatement statement, PendingWrite write) throws SQLException {
		Integer pendingElo = write.pendingElo();
		statement.setString(1, write.uuid.toString());
		statement.setString(2, write.playerName);
		statement.setInt(3, write.wins);
		statement.setInt(4, write.losses);
		statement.setInt(5, write.kills);
		statement.setInt(6, write.deaths);
		statement.setInt(7, pendingElo == null ? PlayerStat.STARTING_ELO : pendingElo);
		statement.setInt(8, write.xp);
		statement.setInt(9, write.runcount);
		statement.setString(10, Objects.toString(write.pareffect, "none"));
		statement.setString(11, Objects.toString(write.proeffect, "none"));
		statement.setString(12, Objects.toString(write.glasscolor, "none"));
		statement.setString(13, Objects.toString(write.killsound, "none"));
		statement.setString(14, Objects.toString(write.winsound, "none"));
		statement.setString(15, Objects.toString(write.taunt, "none"));
		statement.setBoolean(16, pendingElo != null);
		statement.executeUpdate();
		if (pendingElo != null) {
			write.ratingWrite.committed = true;
		}
	}

	private void loadPendingWrites() {
		if (!pendingWritesFile.isFile()) {
			return;
		}
		FileConfiguration configuration;
		try {
			configuration = readYaml(pendingWritesFile);
		} catch (IOException | InvalidConfigurationException exception) {
			SkyWarsReloaded.get().getLogger().warning("Could not read pending SQL player records: " + exception.getMessage());
			File backup = new File(pendingWritesFile.getParentFile(), pendingWritesFile.getName() + ".corrupt-" + System.currentTimeMillis());
			try {
				Files.move(pendingWritesFile.toPath(), backup.toPath());
				SkyWarsReloaded.get().getLogger().warning("Preserved unreadable SQL player records as " + backup.getName());
			} catch (IOException backupException) {
				canWritePendingFile = false;
				SkyWarsReloaded.get().getLogger().severe("Could not preserve unreadable SQL player records. Pending file writes are disabled: "
						+ backupException.getMessage());
			}
			return;
		}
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
				Integer elo = readPendingElo(configuration, path);
				if (elo != null) {
					write.ratingWrite = new RatingWrite(elo);
				}
				write.xp = configuration.getInt(path + "xp");
				write.runcount = configuration.getInt(path + "runcount");
				write.pareffect = configuration.getString(path + "pareffect", "none");
				write.proeffect = configuration.getString(path + "proeffect", "none");
				write.glasscolor = configuration.getString(path + "glasscolor", "none");
				write.killsound = configuration.getString(path + "killsound", "none");
				write.winsound = configuration.getString(path + "winsound", "none");
				write.taunt = configuration.getString(path + "taunt", "none");
				dirtyQueue.put(uuid, write);
			} catch (IllegalArgumentException exception) {
				SkyWarsReloaded.get().getLogger().warning("Ignoring invalid UUID in pending SQL stats file: " + key);
			}
		}
		if (!dirtyQueue.isEmpty()) {
			SkyWarsReloaded.get().getLogger().warning("Loaded " + dirtyQueue.size() + " pending SQL player record(s) from disk");
		}
	}

	static Integer readPendingElo(ConfigurationSection configuration, String path) {
		if (!configuration.isInt(path + "elo")) {
			return null;
		}
		int elo = configuration.getInt(path + "elo");
		// Old queue files also contain snapshots that copied the team's unset post-match rating.
		return elo != 0 || configuration.getBoolean(path + "elo-changed") ? elo : null;
	}

	public void persistPendingWrites() {
		synchronized (pendingWritesLock) {
			writePendingFile();
		}
	}

	private void writePendingFile() {
		if (!canWritePendingFile) {
			return;
		}
		if (dirtyQueue.isEmpty()) {
			deletePendingWritesFile();
			return;
		}
		FileConfiguration configuration = new YamlConfiguration();
		for (Map.Entry<UUID, PendingWrite> entry : dirtyQueue.entrySet()) {
			PendingWrite write = entry.getValue();
			String path = entry.getKey().toString() + ".";
			configuration.set(path + "player_name", write.playerName);
			configuration.set(path + "wins", write.wins);
			configuration.set(path + "losses", write.losses);
			configuration.set(path + "kills", write.kills);
			configuration.set(path + "deaths", write.deaths);
			Integer pendingElo = write.pendingElo();
			configuration.set(path + "elo", pendingElo);
			configuration.set(path + "elo-changed", pendingElo != null);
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
			saveYaml(configuration, pendingWritesFile);
			SkyWarsReloaded.get().getLogger().warning("Persisted " + dirtyQueue.size() + " pending SQL player record(s) to " + pendingWritesFile.getName());
		} catch (IOException exception) {
			SkyWarsReloaded.get().getLogger().severe("Could not persist pending SQL player records: " + exception.getMessage());
		}
	}

	private void deletePendingWritesFile() {
		synchronized (pendingWritesLock) {
			if (canWritePendingFile && dirtyQueue.isEmpty() && pendingWritesFile.exists() && !pendingWritesFile.delete()) {
				SkyWarsReloaded.get().getLogger().warning("Could not remove persisted pending SQL stats file");
			}
		}
	}

	private void scheduleFlushRetry() {
		final SkyWarsReloaded plugin = SkyWarsReloaded.get();
		if (!plugin.serverLoaded() || !retryScheduled.compareAndSet(false, true)) {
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

	private void scheduleStatsLoadRetry(final PlayerStat playerStat, long revision) {
		final SkyWarsReloaded plugin = SkyWarsReloaded.get();
		if (revision != loadRevision) {
			return;
		}
		if (!plugin.serverLoaded()) {
			loadsInProgress.remove(playerStat, revision);
			return;
		}
		new BukkitRunnable() {
			@Override
			public void run() {
				if (revision != loadRevision) {
					return;
				}
				loadsInProgress.remove(playerStat, revision);
				loadStats(playerStat);
			}
		}.runTaskLater(plugin, 100L);
	}

	public void saveStats(final PlayerStat playerStat) {
		if (playerStat == null) {
			return;
		}
		if (!Bukkit.isPrimaryThread()) {
			Bukkit.getScheduler().runTask(SkyWarsReloaded.get(), () -> saveStats(playerStat));
			return;
		}
		if (!playerStat.isInitialized() || PlayerStat.getPlayerStats(playerStat.getId()) != playerStat) {
			return;
		}

		PendingWrite snapshot = new PendingWrite();
		snapshot.uuid = UUID.fromString(playerStat.getId());
		snapshot.playerName = playerStat.getPlayerName();
		snapshot.wins = playerStat.getWins();
		snapshot.losses = playerStat.getLosses();
		snapshot.kills = playerStat.getKills();
		snapshot.deaths = playerStat.getDeaths();
		snapshot.xp = playerStat.getXp();
		snapshot.runcount = playerStat.getRunCount();
		snapshot.pareffect = playerStat.getParticleEffect();
		snapshot.proeffect = playerStat.getProjectileEffect();
		snapshot.glasscolor = playerStat.getGlassColor();
		snapshot.killsound = playerStat.getKillSound();
		snapshot.winsound = playerStat.getWinSound();
		snapshot.taunt = playerStat.getTaunt();

		if (SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled")) {
			dirtyQueue.compute(snapshot.uuid, (uuid, previous) -> {
				if (playerStat.hasEloChange()) {
					snapshot.ratingWrite = new RatingWrite(playerStat.getElo());
				} else if (previous != null) {
					snapshot.ratingWrite = previous.ratingWrite;
				}
				return snapshot;
			});
			playerStat.markEloQueued();
			flushQueue();
		} else {
			snapshot.elo = playerStat.getElo();
			yamlQueue.put(snapshot.uuid, snapshot);
			flushQueue();
		}
	}

	private boolean saveYamlStats(PendingWrite snapshot) {
		try {
			File playerFile = getPlayerFile(snapshot.uuid.toString());
			YamlConfiguration configuration = readYaml(playerFile);
			configuration.set("uuid", snapshot.uuid.toString());
			configuration.set("wins", snapshot.wins);
			configuration.set("losses", snapshot.losses);
			configuration.set("kills", snapshot.kills);
			configuration.set("deaths", snapshot.deaths);
			configuration.set("elo", snapshot.elo);
			configuration.set("xp", snapshot.xp);
			configuration.set("runcount", snapshot.runcount);
			configuration.set("pareffect", snapshot.pareffect);
			configuration.set("proeffect", snapshot.proeffect);
			configuration.set("glasscolor", snapshot.glasscolor);
			configuration.set("killsound", snapshot.killsound);
			configuration.set("winsound", snapshot.winsound);
			configuration.set("taunt", snapshot.taunt);
			saveYaml(configuration, playerFile);
			return true;
		} catch (IOException | InvalidConfigurationException exception) {
			SkyWarsReloaded.get().getLogger().warning("Could not save player " + snapshot.uuid + ": " + exception.getMessage());
			return false;
		}
	}

	public void loadStats(final PlayerStat playerStat) {
		final long revision = loadRevision;
		if (playerStat.isInitialized() || PlayerStat.getPlayerStats(playerStat.getId()) != playerStat
				|| loadsInProgress.putIfAbsent(playerStat, revision) != null) {
			return;
		}
		final boolean sqlEnabled = SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled");
		flushExecutor.execute(() -> {
			if (revision != loadRevision) {
				return;
			}
			PendingWrite loaded;
			try {
				loaded = sqlEnabled ? loadSqlStats(playerStat) : loadYamlStats(playerStat.getId());
			} catch (SQLException | IOException | InvalidConfigurationException exception) {
				SkyWarsReloaded.get().getLogger().warning("Could not load stats for " + playerStat.getId() + ": " + exception.getMessage());
				scheduleStatsLoadRetry(playerStat, revision);
				return;
			}
			SkyWarsReloaded plugin = SkyWarsReloaded.get();
			if (!plugin.isEnabled()) {
				loadsInProgress.remove(playerStat, revision);
				return;
			}
			Bukkit.getScheduler().runTask(plugin, () -> {
				if (revision != loadRevision) {
					return;
				}
				loadsInProgress.remove(playerStat, revision);
				if (PlayerStat.getPlayerStats(playerStat.getId()) == playerStat && !playerStat.isInitialized()) {
					applyPendingWrite(playerStat, loaded);
					playerStat.finishLoading();
				}
			});
		});
	}

	private PendingWrite loadSqlStats(PlayerStat playerStat) throws SQLException {
		UUID uuid = UUID.fromString(playerStat.getId());
		PendingWrite queuedWrite = dirtyQueue.get(uuid);
		Integer queuedElo = queuedWrite == null ? null : queuedWrite.pendingElo();
		PendingWrite loaded;
		if (queuedElo != null) {
			loaded = new PendingWrite();
			loaded.elo = queuedElo;
		} else {
			loaded = loadStoredSqlStats(playerStat, uuid);
		}
		if (queuedWrite != null) {
			loaded.wins = queuedWrite.wins;
			loaded.losses = queuedWrite.losses;
			loaded.kills = queuedWrite.kills;
			loaded.deaths = queuedWrite.deaths;
			loaded.xp = queuedWrite.xp;
			loaded.runcount = queuedWrite.runcount;
			loaded.pareffect = queuedWrite.pareffect;
			loaded.proeffect = queuedWrite.proeffect;
			loaded.glasscolor = queuedWrite.glasscolor;
			loaded.killsound = queuedWrite.killsound;
			loaded.winsound = queuedWrite.winsound;
			loaded.taunt = queuedWrite.taunt;
		}
		return loaded;
	}

	private PendingWrite loadStoredSqlStats(PlayerStat playerStat, UUID uuid) throws SQLException {
		Database database = SkyWarsReloaded.getDb();
		if (database == null) {
			throw new SQLException("Database is not connected");
		}

		try (Connection connection = database.getConnection()) {
			PendingWrite stored = readSqlStats(connection, uuid);
			if (stored == null) {
				database.createNewPlayer(connection, playerStat.getId(), playerStat.getPlayerName());
				stored = readSqlStats(connection, uuid);
				if (stored == null) {
					throw new SQLException("The player record disappeared during loading");
				}
			}
			return stored;
		}
	}

	private PendingWrite readSqlStats(Connection connection, UUID uuid) throws SQLException {
		String query = "SELECT `wins`, `losses`, `kills`, `deaths`, `elo`, `xp`, `runcount`, `pareffect`, `proeffect`, `glasscolor`, `killsound`, `winsound`, `taunt` "
				+ "FROM `sw_player` WHERE `uuid` = ? LIMIT 1;";
		try (PreparedStatement statement = connection.prepareStatement(query)) {
			statement.setString(1, uuid.toString());
			try (ResultSet resultSet = statement.executeQuery()) {
				if (!resultSet.next()) {
					return null;
				}
				PendingWrite loaded = new PendingWrite();
				loaded.wins = resultSet.getInt("wins");
				loaded.losses = resultSet.getInt("losses");
				loaded.kills = resultSet.getInt("kills");
				loaded.deaths = resultSet.getInt("deaths");
				int elo = resultSet.getInt("elo");
				loaded.elo = resultSet.wasNull() ? PlayerStat.STARTING_ELO : elo;
				loaded.xp = resultSet.getInt("xp");
				loaded.runcount = resultSet.getInt("runcount");
				loaded.pareffect = resultSet.getString("pareffect");
				loaded.proeffect = resultSet.getString("proeffect");
				loaded.glasscolor = resultSet.getString("glasscolor");
				loaded.killsound = resultSet.getString("killsound");
				loaded.winsound = resultSet.getString("winsound");
				loaded.taunt = resultSet.getString("taunt");
				return loaded;
			}
		}
	}

	private PendingWrite loadYamlStats(String uuid) throws IOException, InvalidConfigurationException {
		PendingWrite queuedWrite = yamlQueue.get(UUID.fromString(uuid));
		if (queuedWrite != null) {
			return queuedWrite;
		}
		YamlConfiguration configuration = readYaml(getPlayerFile(uuid));
		PendingWrite loaded = new PendingWrite();
		loaded.wins = configuration.getInt("wins");
		loaded.losses = configuration.getInt("losses");
		loaded.kills = configuration.getInt("kills");
		loaded.deaths = configuration.getInt("deaths");
		loaded.elo = readYamlElo(configuration);
		loaded.xp = configuration.getInt("xp");
		loaded.runcount = configuration.getInt("runcount");
		loaded.pareffect = configuration.getString("pareffect", "none");
		loaded.proeffect = configuration.getString("proeffect", "none");
		loaded.glasscolor = configuration.getString("glasscolor", "none");
		loaded.killsound = configuration.getString("killsound", "none");
		loaded.winsound = configuration.getString("winsound", "none");
		loaded.taunt = configuration.getString("taunt", "none");
		return loaded;
	}

	static int readYamlElo(ConfigurationSection configuration) throws InvalidConfigurationException {
		if (configuration.contains("elo") && !configuration.isInt("elo")) {
			throw new InvalidConfigurationException("Player ELO must be an integer");
		}
		return configuration.getInt("elo", PlayerStat.STARTING_ELO);
	}

	private static YamlConfiguration readYaml(File file) throws IOException, InvalidConfigurationException {
		YamlConfiguration configuration = new YamlConfiguration();
		if (file.exists()) {
			configuration.load(file);
		}
		return configuration;
	}

	private static void saveYaml(FileConfiguration configuration, File file) throws IOException {
		File temporaryFile = new File(file.getParentFile(), file.getName() + ".tmp");
		configuration.save(temporaryFile);
		try {
			Files.move(temporaryFile.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING,
					StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException ignored) {
			Files.move(temporaryFile.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private File getPlayerFile(String uuid) throws IOException {
		File directory = new File(SkyWarsReloaded.get().getDataFolder(), "player_data");
		Files.createDirectories(directory.toPath());
		return new File(directory, uuid + ".yml");
	}

	private void applyPendingWrite(PlayerStat playerStat, PendingWrite write) {
		playerStat.setWins(write.wins);
		playerStat.setLosts(write.losses);
		playerStat.setKills(write.kills);
		playerStat.setDeaths(write.deaths);
		playerStat.setElo(write.elo);
		playerStat.setXp(write.xp);
		playerStat.setRunCount(write.runcount);
		playerStat.setParticleEffect(write.pareffect);
		playerStat.setProjectileEffect(write.proeffect);
		playerStat.setGlassColor(write.glasscolor);
		playerStat.setKillSound(write.killsound);
		playerStat.setWinSound(write.winsound);
		playerStat.setTaunt(write.taunt);
	}

	public void removePlayerData(String id, Consumer<Boolean> completion) {
		boolean sqlEnabled = SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled");
		flushExecutor.execute(() -> {
			boolean deleted = false;
			try {
				if (sqlEnabled) {
					Database database = SkyWarsReloaded.getDb();
					if (database == null) {
						throw new SQLException("Database is not connected");
					}
					try (Connection connection = database.getConnection();
							PreparedStatement statement = connection.prepareStatement("DELETE FROM `sw_player` WHERE `uuid` = ?;")) {
						statement.setString(1, id);
						statement.executeUpdate();
					}
					dirtyQueue.remove(UUID.fromString(id));
					persistPendingWrites();
				} else {
					Files.deleteIfExists(getPlayerFile(id).toPath());
					yamlQueue.remove(UUID.fromString(id));
				}
				deleted = true;
			} catch (IOException | SQLException exception) {
				SkyWarsReloaded.get().getLogger().warning("Could not clear player " + id + ": " + exception.getMessage());
			}
			final boolean success = deleted;
			SkyWarsReloaded plugin = SkyWarsReloaded.get();
			if (plugin.isEnabled()) {
				Bukkit.getScheduler().runTask(plugin, () -> completion.accept(success));
			}
		});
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
		boolean sqlEnabled = SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled");
		PermissionAttachment attachment = playerStat.getPerms();
		flushExecutor.execute(() -> {
			try {
				List<String> permissions = sqlEnabled
						? readSqlPermissions(playerStat.getId())
						: readYaml(getPlayerFile(playerStat.getId())).getStringList("permissions");
				SkyWarsReloaded plugin = SkyWarsReloaded.get();
				if (plugin.isEnabled()) {
					Bukkit.getScheduler().runTask(plugin, () -> {
						if (PlayerStat.getPlayerStats(playerStat.getId()) == playerStat && playerStat.getPerms() == attachment) {
							for (String permission : permissions) {
								playerStat.addPerm(permission, false);
							}
						}
					});
				}
			} catch (IOException | InvalidConfigurationException | SQLException exception) {
				SkyWarsReloaded.get().getLogger().warning("Could not load permissions for "
						+ playerStat.getId() + ": " + exception.getMessage());
			}
		});
	}

	private List<String> readSqlPermissions(String uuid) throws SQLException {
		List<String> permissions = new ArrayList<>();
		Database database = SkyWarsReloaded.getDb();
		if (database == null) {
			return permissions;
		}
		try (Connection connection = database.getConnection();
				PreparedStatement statement = connection.prepareStatement("SELECT `permissions` FROM `sw_permissions` WHERE `uuid` = ?;")) {
			statement.setString(1, uuid);
			try (ResultSet rows = statement.executeQuery()) {
				while (rows.next()) {
					permissions.add(rows.getString("permissions"));
				}
			}
		}
		return permissions;
	}

	public void savePerms(PlayerStat playerStat) {
		List<String> permissions = new ArrayList<>(playerStat.getPerms().getPermissions().keySet());
		boolean sqlEnabled = SkyWarsReloaded.get().getConfig().getBoolean("sqldatabase.enabled");
		String uuid = playerStat.getId();
		String playerName = playerStat.getPlayerName();
		flushExecutor.execute(() -> {
			try {
				if (sqlEnabled) {
					saveSqlPermissions(uuid, playerName, permissions);
				} else {
					File playerFile = getPlayerFile(uuid);
					YamlConfiguration configuration = readYaml(playerFile);
					configuration.set("permissions", permissions);
					saveYaml(configuration, playerFile);
				}
			} catch (IOException | InvalidConfigurationException | SQLException exception) {
				SkyWarsReloaded.get().getLogger().warning("Could not save permissions for " + uuid + ": " + exception.getMessage());
			}
		});
	}

	private void saveSqlPermissions(String uuid, String playerName, List<String> permissions) throws SQLException {
		Database database = SkyWarsReloaded.getDb();
		if (database == null || permissions.isEmpty()) {
			return;
		}
		String query = "INSERT INTO `sw_permissions` (`uuid`, `playername`, `permissions`) VALUES (?, ?, ?) "
				+ "ON DUPLICATE KEY UPDATE `permissions` = `permissions`;";
		try (Connection connection = database.getConnection();
				PreparedStatement statement = connection.prepareStatement(query)) {
			statement.setString(1, uuid);
			statement.setString(2, playerName);
			for (String permission : permissions) {
				statement.setString(3, permission);
				statement.addBatch();
			}
			statement.executeBatch();
		}
	}
}
