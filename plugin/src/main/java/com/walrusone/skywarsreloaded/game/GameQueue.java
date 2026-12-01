package com.walrusone.skywarsreloaded.game;

import java.util.LinkedList;
import java.util.Queue;

import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.managers.MatchManager;

public class GameQueue {

	private final Queue<PlayerCard> queue = new LinkedList<>();
	private final GameMap map;
	private BukkitTask task;
	
	public void clear() {
		queue.clear();
		if (task != null) {
			task.cancel();
			task = null;
		}
	}
	GameQueue(GameMap g) {
		map = g;
	}
	
	public void add(PlayerCard pCard) {
		if (!queue.contains(pCard)) {
			queue.add(pCard);
		}
		sendToGame();
	}

	void remove(PlayerCard pCard) {
		queue.remove(pCard);
		if (queue.isEmpty()) {
			clear();
		}
	}

	boolean hasPendingPlayers() {
		return !queue.isEmpty();
	}

	private void sendToGame() {
		if (task != null || queue.isEmpty() || !SkyWarsReloaded.get().isEnabled()) {
			return;
		}
		task = Bukkit.getScheduler().runTaskLater(SkyWarsReloaded.get(), () -> {
			task = null;
			PlayerCard next = queue.poll();
			try {
				if (next != null) {
					MatchManager.get().teleportToArena(map, next);
				}
			} finally {
				sendToGame();
			}
		}, 2L);
	}
}
