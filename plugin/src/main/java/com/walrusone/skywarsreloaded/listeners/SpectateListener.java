package com.walrusone.skywarsreloaded.listeners;

import java.util.HashMap;

import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.enums.GameType;
import com.walrusone.skywarsreloaded.game.GameMap;
import com.walrusone.skywarsreloaded.menus.gameoptions.objects.CoordLoc;
import com.walrusone.skywarsreloaded.managers.MatchManager;
import com.walrusone.skywarsreloaded.utilities.Messaging;
import com.walrusone.skywarsreloaded.utilities.PatrolUtils;
import com.walrusone.skywarsreloaded.utilities.Util;

public class SpectateListener implements Listener{
        
        private HashMap<String, BukkitTask> teleportRequests = new HashMap<>();
                
        @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
        public void onPlayerTeleport(PlayerTeleportEvent e) {
                final Player player = e.getPlayer();
                if (PatrolUtils.isPatrolling(player)) return;
                final GameMap gameMap = MatchManager.get().getSpectatorMap(player);
                if (gameMap == null || player.hasPermission("sw.opteleport")) {
                        return;
                }
                if (e.getCause() != TeleportCause.END_PORTAL) {
                        e.setCancelled(true);
                }
        }
        
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSpectatorDamaged(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        Player player = (Player) event.getEntity();
        MatchManager manager = MatchManager.get();
        GameMap gameMap = manager.getSpectatorMap(player);
        if (gameMap == null) {
            return;
        }
        World world = gameMap.getCurrentWorld();
        if (!manager.canUseArenaPlayer(player, gameMap, world, gameMap.getRound())) {
            return;
        }
        event.setCancelled(true);
        CoordLoc spawn = gameMap.getSpectateSpawn();
        if (event.getCause() == DamageCause.VOID && spawn != null && !player.isDead()) {
            player.teleport(new Location(world, spawn.getX(), spawn.getY(), spawn.getZ()), TeleportCause.END_PORTAL);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)
                || event.getRawSlot() < event.getView().getTopInventory().getSize()
                || event.getRawSlot() >= event.getView().countSlots()) {
            return;
        }
        Player player = (Player) event.getWhoClicked();
        MatchManager manager = MatchManager.get();
        GameMap gameMap = manager.getSpectatorMap(player);
        if (gameMap == null || player.isDead()
                || !manager.canUseArenaPlayer(player, gameMap, gameMap.getCurrentWorld(), gameMap.getRound())) {
            return;
        }

        int slot = event.getSlot();
        if (slot == 8) {
            event.setCancelled(true);
            player.closeInventory();
            manager.removeSpectator(player);
        } else if (slot == 7) {
            event.setCancelled(true);
            boolean available = GameMap.getPlayableArenas(GameType.ALL).stream().anyMatch(GameMap::canAddPlayer);
            if (!available) {
                return;
            }
            player.closeInventory();
            Util.get().cancelFireworks(player);
            player.setAllowFlight(false);
            player.setFlying(false);
            if (gameMap.getTeamSize() > 1 && gameMap.mapContainsDead(player.getUniqueId())) {
                gameMap.removePlayer(player.getUniqueId());
            }
            manager.removeSpectator(player, true);

            new BukkitRunnable() {
                @Override
                public void run() {
                    if (!manager.isCurrentPlayer(player) || player.isDead() || manager.isSpectating(player)
                            || manager.getPlayerMap(player) != null || !Util.get().isSpawnWorld(player.getWorld())) {
                        return;
                    }
                    if (!manager.joinGame(player, GameType.ALL)) {
                        player.sendMessage(new Messaging.MessageFormatter().format("error.could-not-join"));
                    }
                }
            }.runTaskLater(SkyWarsReloaded.get(), 5L);
        } else if (slot >= 9 && slot <= 35) {
            event.setCancelled(true);
            ItemStack item = event.getCurrentItem();
            if (item == null || item.getType() == Material.AIR || !item.hasItemMeta() || !item.getItemMeta().hasDisplayName()) {
                return;
            }
            String name = ChatColor.stripColor(item.getItemMeta().getDisplayName());
            Player target = SkyWarsReloaded.get().getServer().getPlayerExact(name);
            if (target != null && manager.getPlayerMap(target) == gameMap && !manager.isSpectating(target)
                    && !target.isDead() && target.getWorld() == gameMap.getCurrentWorld()) {
                player.closeInventory();
                player.teleport(target.getLocation(), TeleportCause.END_PORTAL);
            }
        }
    }

        @EventHandler(priority = EventPriority.NORMAL)
        public void onPlayerMove(PlayerMoveEvent e) {
                if(teleportRequests.containsKey(e.getPlayer().getUniqueId().toString())) {
                        if (!(e.getTo().getBlockX() == e.getFrom().getBlockX() && e.getTo().getBlockY() == e.getFrom().getBlockY() && e.getTo().getBlockZ() == e.getFrom().getBlockZ())) {
                                e.getPlayer().sendMessage(new Messaging.MessageFormatter().format("error.spectate-cancelled"));
                                teleportRequests.get(e.getPlayer().getUniqueId().toString()).cancel();
                                teleportRequests.remove(e.getPlayer().getUniqueId().toString());
                        }
                }
        }
}
