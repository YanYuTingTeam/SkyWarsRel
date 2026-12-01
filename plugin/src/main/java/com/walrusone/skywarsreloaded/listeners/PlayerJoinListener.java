package com.walrusone.skywarsreloaded.listeners;

import com.walrusone.skywarsreloaded.game.GameMap;
import com.walrusone.skywarsreloaded.game.PlayerData;
import com.walrusone.skywarsreloaded.managers.MatchManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.Listener;
import net.md_5.bungee.api.ChatColor;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import com.walrusone.skywarsreloaded.utilities.PatrolUtils;
import com.walrusone.skywarsreloaded.utilities.ShowDamageManager;

public class PlayerJoinListener implements Listener
{
	@EventHandler
    public void onJoin(PlayerJoinEvent event) {
		event.setJoinMessage(null);
		Player player = event.getPlayer();
		MatchManager matches = MatchManager.get();
		Bukkit.getScheduler().runTaskLater(SkyWarsReloaded.get(), () -> {
			if (!matches.isCurrentPlayer(player)) {
				return;
			}
			sendToLobbyIfNeeded(player, matches);
			ShowDamageManager damage = SkyWarsReloaded.getShowDamageManager();
			String message = damage.isShowDamageEnabled(player.getUniqueId())
					? SkyWarsReloaded.getExtConfig().getShon_notif()
					: SkyWarsReloaded.getExtConfig().getShoff_notif();
			player.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
		}, 1L);
		if (SkyWarsReloaded.getCfg().promptForResource()) {
			Bukkit.getScheduler().runTaskLater(SkyWarsReloaded.get(), () -> {
				if (matches.isCurrentPlayer(player)) {
					player.setResourcePack(SkyWarsReloaded.getCfg().getResourceLink());
				}
			}, 20L);
		}
		PlayerStat.startSession(player);
    }

	private void sendToLobbyIfNeeded(Player player, MatchManager matches) {
		Location spawn = SkyWarsReloaded.getCfg().getSpawn();
		PlayerData data = PlayerData.getPlayerData(player.getUniqueId());
		if (spawn == null || player.isDead() || player.getHealth() <= 0 || PatrolUtils.isPatrolling(player)
				|| (data != null && data.isRestoreOnRespawn())
				|| matches.getPlayerMap(player) != null || matches.isSpectating(player)) {
			return;
		}
		if (SkyWarsReloaded.getCfg().teleportOnJoin() || GameMap.getMaps().stream()
				.anyMatch(map -> map.getCurrentWorld() == player.getWorld())) {
			player.teleport(spawn);
		}
	}
}
