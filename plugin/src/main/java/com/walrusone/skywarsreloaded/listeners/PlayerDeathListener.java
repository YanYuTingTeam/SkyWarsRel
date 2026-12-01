package com.walrusone.skywarsreloaded.listeners;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.enums.MatchState;
import com.walrusone.skywarsreloaded.game.GameMap;
import com.walrusone.skywarsreloaded.game.PlayerCard;
import com.walrusone.skywarsreloaded.game.PlayerData;
import com.walrusone.skywarsreloaded.managers.MatchManager;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import com.walrusone.skywarsreloaded.menus.gameoptions.objects.CoordLoc;
import com.walrusone.skywarsreloaded.utilities.Util;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

public class PlayerDeathListener implements Listener {
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        MatchManager manager = MatchManager.get();
        Player player = event.getEntity();
        if (!manager.isCurrentPlayer(player)) {
            return;
        }
        GameMap spectatorMap = manager.getSpectatorMap(player);
        if (spectatorMap != null && player.getWorld() == spectatorMap.getCurrentWorld()) {
            protectDuringRespawn(event, spectatorMap);
            return;
        }

        GameMap arena = manager.getPlayerMap(player);
        if (arena == null) {
            return;
        }
        EntityDamageEvent lastDamage = player.getLastDamageCause();
        DamageCause cause = lastDamage == null ? DamageCause.CUSTOM : lastDamage.getCause();
        if (player.getWorld() != arena.getCurrentWorld()) {
            manager.playerLeave(player, cause, true, false, true);
            return;
        }
        if (arena.getMatchState() == MatchState.ENDING) {
            protectDuringRespawn(event, arena);
            return;
        }

        player.getInventory().clear();
        player.getInventory().setArmorContents(new ItemStack[4]);
        event.setDeathMessage("");
        manager.playerLeave(player, cause, false, true, true);
    }

    private void protectDuringRespawn(PlayerDeathEvent event, GameMap gameMap) {
        event.setKeepInventory(true);
        event.setKeepLevel(true);
        event.setDroppedExp(0);
        event.getDrops().clear();
        event.setDeathMessage("");
        MatchManager.get().scheduleArenaRespawn(event.getEntity(), gameMap);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        MatchManager manager = MatchManager.get();
        Player player = event.getPlayer();
        PlayerData data = PlayerData.getPlayerData(player.getUniqueId());
        if (data != null && data.getPlayer() == player && data.isRestoreOnRespawn()) {
            respawnInLobby(event, player, data);
            return;
        }

        GameMap spectatorMap = manager.getSpectatorMap(player);
        if (spectatorMap != null && spectatorMap.getCurrentWorld() == player.getWorld()) {
            Location spawn = spectatorSpawn(spectatorMap);
            if (spawn != null) {
                event.setRespawnLocation(spawn);
                return;
            }
        }

        GameMap arena = manager.getPlayerMap(player);
        if (arena != null && arena.getMatchState() == MatchState.ENDING) {
            PlayerCard card = arena.getPlayerCard(player);
            CoordLoc spawn = card == null ? null : card.getTeamCard().getSpawn();
            World world = arena.getCurrentWorld();
            if (spawn != null && world != null && player.getWorld() == world) {
                event.setRespawnLocation(new Location(world, spawn.getX() + 0.5, spawn.getY() + 2, spawn.getZ() + 0.5));
                return;
            }
        }

        if (data != null && data.getPlayer() == player) {
            GameMap deadArena = manager.getDeadPlayerMap(player);
            Location spawn = deadArena == null ? null : spectatorSpawn(deadArena);
            if (deadArena != null && spawn != null && SkyWarsReloaded.getCfg().spectateEnable()
                    && deadArena.getMatchState() != MatchState.OFFLINE) {
                long round = deadArena.getRound();
                World world = spawn.getWorld();
                event.setRespawnLocation(spawn);
                new BukkitRunnable() {
                    @Override
                    public void run() {
                        if (!manager.isCurrentPlayer(player) || PlayerData.getPlayerData(player.getUniqueId()) != data
                                || player.isDead() || player.getWorld() != world) {
                            return;
                        }
                        if (manager.canUseArenaPlayer(player, deadArena, world, round)
                                && deadArena.mapContainsDead(player.getUniqueId()) && !data.isRestoreOnRespawn()
                                && manager.tryAddSpectator(deadArena, player)) {
                            return;
                        }
                        manager.restoreAfterRespawn(player, data);
                    }
                }.runTaskLater(SkyWarsReloaded.get(), 1L);
                return;
            }
            respawnInLobby(event, player, data);
        } else if (Util.get().isSpawnWorld(player.getWorld())) {
            Location spawn = SkyWarsReloaded.getCfg().getSpawn();
            if (spawn != null && spawn.getWorld() != null) {
                event.setRespawnLocation(spawn);
            }
            PlayerStat.updatePlayer(player.getUniqueId().toString());
        }
    }

    private void respawnInLobby(PlayerRespawnEvent event, Player player, PlayerData data) {
        Location lobby = SkyWarsReloaded.getCfg().getSpawn();
        if (lobby != null && lobby.getWorld() != null) {
            event.setRespawnLocation(lobby);
        }
        new BukkitRunnable() {
            @Override
            public void run() {
                MatchManager.get().restoreAfterRespawn(player, data);
            }
        }.runTaskLater(SkyWarsReloaded.get(), 1L);
    }

    private Location spectatorSpawn(GameMap arena) {
        CoordLoc spawn = arena.getSpectateSpawn();
        World world = arena.getCurrentWorld();
        if (spawn == null || world == null) {
            return null;
        }
        return new Location(world, spawn.getX(), spawn.getY(), spawn.getZ());
    }
}
