package com.walrusone.skywarsreloaded.managers;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

import org.bukkit.*;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;

public class WorldManager {

	private static final List<String> WORLD_SESSION_FILES = Arrays.asList("uid.dat", "session.dat", "session.lock");
	private final Map<String, String> failures = new HashMap<>();

	public World createEmptyWorld(String name, World.Environment environment) {
		if (Bukkit.getWorld(name) != null) {
			return null;
		}
		return loadEditedWorld(name, environment);
	}

	public World loadEditedWorld(String name, World.Environment environment) {
		try {
			worldPath(Bukkit.getWorldContainer(), name);
			World world = Bukkit.getWorld(name);
			if (world == null) {
				world = createWorld(name, environment);
			}
			clearFailure("open", name);
			return world;
		} catch (IOException | RuntimeException exception) {
			reportFailure("open", name, exception.getMessage());
			return null;
		}
	}

	private World createWorld(String worldName, World.Environment environment) throws IOException {
		WorldCreator worldCreator = new WorldCreator(worldName);
        worldCreator.environment(environment);
        worldCreator.generateStructures(false);
        worldCreator.generator(SkyWarsReloaded.getNMS().getChunkGenerator());
		World world = worldCreator.createWorld();
		if (world == null || Bukkit.getWorld(worldName) != world) {
			throw new IOException("Bukkit did not load the world");
		}
        world.setDifficulty(Difficulty.NORMAL);
        world.setSpawnFlags(true, true);
        world.setPVP(true);
        world.setStorm(false);
        world.setThundering(false);
        world.setWeatherDuration(Integer.MAX_VALUE);
        world.setKeepSpawnInMemory(false);
	    world.setTicksPerAnimalSpawns(1);
	    world.setTicksPerMonsterSpawns(1);
	    world.setAutoSave(false);

		SkyWarsReloaded.getNMS().setGameRule(world,"doMobSpawning", "false");
		SkyWarsReloaded.getNMS().setGameRule(world,"mobGriefing", "false");
		SkyWarsReloaded.getNMS().setGameRule(world,"doFireTick", "false");
		SkyWarsReloaded.getNMS().setGameRule(world,"showDeathMessages", "false");
		SkyWarsReloaded.getNMS().setGameRule(world,"announceAdvancements", "false");

		return world;
	}
	
	public boolean unloadWorld(String name, boolean save) {
		try {
			World world = Bukkit.getWorld(name);
			if (world != null && (!Bukkit.unloadWorld(world, save) || Bukkit.getWorld(name) != null)) {
				reportFailure("unload", name, "Bukkit refused to unload the world");
				return false;
			}
			failures.remove("unload:" + name);
			return true;
		} catch (RuntimeException exception) {
			reportFailure("unload", name, exception.getMessage());
			return false;
		}
	}

	public World loadWorldFromTemplate(String name, World.Environment environment) {
		try {
			Path source = worldPath(new File(SkyWarsReloaded.get().getDataFolder(), "maps"), name);
			Path target = worldPath(Bukkit.getWorldContainer(), name);
			if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS) || source.equals(target)) {
				throw new IOException("Map template is missing or invalid");
			}
			if (!unloadWorld(name, false)) {
				return null;
			}
			deleteTree(target);
			copyTree(source, target);
			World world = createWorld(name, environment);
			failures.remove("load:" + name);
			return world;
		} catch (IOException | RuntimeException exception) {
			reportFailure("load", name, exception.getMessage());
			return null;
		}
	}
	
	public boolean saveWorldTemplate(String name) {
		Path staging = null;
		Path backup = null;
		try {
			File dataFolder = SkyWarsReloaded.get().getDataFolder();
			Path source = worldPath(Bukkit.getWorldContainer(), name);
			Path target = worldPath(new File(dataFolder, "maps"), name);
			if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS) || source.equals(target)) {
				throw new IOException("Edited world files are missing or invalid");
			}
			Files.createDirectories(target.getParent());
			staging = Files.createTempDirectory(dataFolder.toPath(), "map-save-");
			Path replacement = staging.resolve("new");
			copyTree(source, replacement);
			if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
				backup = Files.move(target, staging.resolve("previous"));
			}
			try {
				Files.move(replacement, target);
			} catch (IOException | RuntimeException exception) {
				if (backup != null) {
					Files.move(backup, target);
				}
				throw exception;
			}
			backup = null;
			clearFailure("save", name);
			return true;
		} catch (IOException | RuntimeException exception) {
			String detail = exception.getMessage();
			if (backup != null && Files.exists(backup, LinkOption.NOFOLLOW_LINKS)) {
				detail += " (template backup: " + backup + ")";
			}
			reportFailure("save", name, detail);
			return false;
		} finally {
			if (staging != null && (backup == null || !Files.exists(backup, LinkOption.NOFOLLOW_LINKS))) {
				deleteWorld(staging.toFile());
			}
		}
	}

	static void copyTree(Path source, Path target) throws IOException {
		if (Files.isSymbolicLink(source)) {
			throw new IOException("Symbolic link in world files: " + source);
		}
		if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
			Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
			return;
		}
		Files.createDirectories(target);
		try (DirectoryStream<Path> children = Files.newDirectoryStream(source)) {
			for (Path child : children) {
				String filename = child.getFileName().toString();
				if (!WORLD_SESSION_FILES.contains(filename)) {
					copyTree(child, target.resolve(filename));
				}
			}
		}
	}

	public boolean deleteWorld(String name) {
		try {
			Path path = worldPath(Bukkit.getWorldContainer(), name);
			return unloadWorld(name, false) && deleteWorld(path.toFile());
		} catch (IOException | RuntimeException exception) {
			reportFailure("delete", name, exception.getMessage());
			return false;
		}
	}

	public boolean deleteWorld(File path) {
		try {
			deleteTree(path.toPath());
			failures.remove("delete:" + path);
			return true;
		} catch (IOException | RuntimeException exception) {
			reportFailure("delete", path.toString(), exception.getMessage());
			return false;
		}
	}

	static void deleteTree(Path path) throws IOException {
		if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
			try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
				for (Path child : children) {
					deleteTree(child);
				}
			}
		}
		Files.deleteIfExists(path);
	}

	private static Path worldPath(File directory, String name) throws IOException {
		Path root = directory.toPath().toAbsolutePath().normalize();
		Path path = root.resolve(name).normalize();
		if (!root.equals(path.getParent()) || !path.getFileName().toString().equals(name)) {
			throw new IOException("Invalid world name");
		}
		return path;
	}

	public void reportFailure(String operation, String name, String detail) {
		String message = (detail == null ? "Unknown error" : detail).replaceAll("[\\r\\n]+", " ");
		if (!message.equals(failures.put(operation + ":" + name, message))) {
			SkyWarsReloaded.get().getLogger().severe("Failed to " + operation + " world "
					+ name.replaceAll("[\\r\\n]+", " ") + ": " + message);
		}
	}

	public void clearFailure(String operation, String name) {
		failures.remove(operation + ":" + name);
	}
}


