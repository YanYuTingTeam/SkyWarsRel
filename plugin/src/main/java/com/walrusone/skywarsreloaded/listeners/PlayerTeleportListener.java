package com.walrusone.skywarsreloaded.listeners;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.config.Config;
import com.walrusone.skywarsreloaded.enums.MatchState;
import com.walrusone.skywarsreloaded.game.GameMap;
import com.walrusone.skywarsreloaded.managers.MatchManager;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import com.walrusone.skywarsreloaded.utilities.PatrolUtils;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.ItemStack;

public class PlayerTeleportListener implements Listener {

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void restrictArenaTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (event.getTo() == null || PatrolUtils.isPatrolling(player)) {
            return;
        }
        GameMap gameMap = MatchManager.get().getPlayerMap(player);
        TeleportCause cause = event.getCause();
        if (gameMap == null || event.getTo().getWorld() == event.getFrom().getWorld()
                || cause == TeleportCause.END_PORTAL || player.hasPermission("sw.opteleport")) {
            return;
        }
        MatchState state = gameMap.getMatchState();
        if (cause != TeleportCause.ENDER_PEARL || state == MatchState.ENDING || state == MatchState.WAITINGSTART) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void updateLobbyItems(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (event.getTo() == null || PatrolUtils.isPatrolling(player) || MatchManager.get().getPlayerMap(player) != null) {
            return;
        }
        Config config = SkyWarsReloaded.getCfg();
        Location spawn = config.getSpawn();
        if (spawn == null || spawn.getWorld() == null) {
            return;
        }
        World lobby = spawn.getWorld();
        boolean fromLobby = event.getFrom().getWorld() == lobby;
        boolean toLobby = event.getTo().getWorld() == lobby;
        if (!fromLobby && toLobby) {
            PlayerStat.updatePlayer(player.getUniqueId().toString());
        } else if (fromLobby && !toLobby) {
            if (config.lobbyBoardEnabled()) {
                player.setScoreboard(Bukkit.getScoreboardManager().getNewScoreboard());
            }
            if (config.optionsMenuEnabled()) {
                removeLobbyItem(player, config.getOptionsSlot(), "optionselect");
            }
            if (config.joinMenuEnabled() && player.hasPermission("sw.join")) {
                removeLobbyItem(player, config.getJoinSlot(), "joinselect");
            }
            if (config.spectateMenuEnabled() && player.hasPermission("sw.spectate")) {
                removeLobbyItem(player, config.getSpectateSlot(), "spectateselect");
            }
        }
    }

    private void removeLobbyItem(Player player, int slot, String key) {
        ItemStack item = player.getInventory().getItem(slot);
        if (item != null && item.equals(SkyWarsReloaded.getIM().getItem(key))) {
            player.getInventory().clear(slot);
        }
    }
}
