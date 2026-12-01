package com.walrusone.skywarsreloaded.utilities;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.enums.GameType;
import com.walrusone.skywarsreloaded.enums.MatchState;
import com.walrusone.skywarsreloaded.game.GameMap;
import com.walrusone.skywarsreloaded.managers.MatchManager;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

public class MatchUtils {

    private static final Map<UUID, String> pendingPlayers = new ConcurrentHashMap<>();
    private static final Map<UUID, BukkitTask> pendingTasks = new ConcurrentHashMap<>();
    private static final long PENDING_TIMEOUT_TICKS = 100L;

    /** BungeeCord serverinvite payload: playerUUID,inviterUUID. */
    public static void handleProxyChannelMessage(String message) {
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(SkyWarsReloaded.get(), () -> handleProxyChannelMessage(message));
            return;
        }
        Logger logger = SkyWarsReloaded.get().getLogger();
        String[] parts = message.split(",", -1);
        if (parts.length < 2) {
            logger.warning("MatchUtils > Proxy 消息格式错误: " + message);
            return;
        }

        UUID playerUUID;
        UUID inviterUUID;
        try {
            playerUUID = UUID.fromString(parts[0].trim());
            inviterUUID = UUID.fromString(parts[1].trim());
        } catch (IllegalArgumentException e) {
            logger.warning("MatchUtils > UUID 格式错误: " + message);
            return;
        }

        Player inviter = Bukkit.getPlayer(inviterUUID);
        GameMap targetGame = inviter == null ? null : MatchManager.get().getPlayerMap(inviter);
        queueInvite(playerUUID, targetGame == null ? "" : targetGame.getName());
    }

    /** Redis match payload: playerUUID,mode,arenaName. */
    public static void handleRedisMessage(String message) {
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(SkyWarsReloaded.get(), () -> handleRedisMessage(message));
            return;
        }
        Logger logger = SkyWarsReloaded.get().getLogger();
        String[] parts = message.split(",", -1);
        if (parts.length < 3) {
            logger.warning("MatchUtils > Redis 消息格式错误: " + message);
            return;
        }

        UUID playerUUID;
        try {
            playerUUID = UUID.fromString(parts[0].trim());
        } catch (IllegalArgumentException e) {
            logger.warning("MatchUtils > UUID 格式错误: " + message);
            return;
        }
        queueInvite(playerUUID, parts[2].trim());
    }

    private static void queueInvite(UUID playerId, String arenaName) {
        addPendingPlayer(playerId, arenaName);
        Player player = Bukkit.getPlayer(playerId);
        if (player != null && player.isOnline()) {
            Bukkit.getScheduler().runTaskLater(SkyWarsReloaded.get(), () -> handlePendingPlayer(player), 2L);
        }
    }

    public static void handlePendingPlayer(Player player) {
        UUID uuid = player.getUniqueId();
        if (!player.isOnline() || Bukkit.getPlayer(uuid) != player) {
            return;
        }
        PlayerStat stats = PlayerStat.getPlayerStats(uuid);
        if (stats == null || !stats.isInitialized()) {
            return;
        }
        String arenaName = consumePendingPlayer(uuid);
        if (arenaName == null || PatrolUtils.isPatrolling(player)) {
            return;
        }
        GameMap targetGame = arenaName.isEmpty() ? null : GameMap.getMap(arenaName);
        if (targetGame != null && targetGame == MatchManager.get().getPlayerMap(player)) {
            return;
        }
        if (targetGame == null || !targetGame.canAddPlayer()) {
            targetGame = getBestArena();
        }
        transferPlayer(player, targetGame);
    }

    public static void transferPlayer(Player player, GameMap targetGame) {
        if (player == null || !player.isOnline() || player.isDead() || targetGame == null || !targetGame.canAddPlayer()) {
            return;
        }
        if (PatrolUtils.isPatrolling(player)) {
            SkyWarsReloaded.get().getLogger().info("MatchUtils > 玩家处于巡查模式, 跳过匹配: " + player.getName());
            return;
        }

        MatchManager matches = MatchManager.get();
        GameMap currentGame = matches.getPlayerMap(player);
        if (currentGame != null) {
            if (currentGame == targetGame || currentGame.getMatchState() != MatchState.WAITINGSTART) {
                return;
            }
            matches.playerLeave(player, null, true, false, false, true);
        }
        if (matches.isSpectating(player)) {
            matches.removeSpectator(player, true);
        }

        if (targetGame.addPlayers(null, player)) {
            SkyWarsReloaded.get().getLogger().info("MatchUtils > 玩家 " + player.getName() + " 已加入游戏: " + targetGame.getName());
        } else {
            SkyWarsReloaded.get().getLogger().info("MatchUtils > 玩家 " + player.getName() + " 加入游戏失败: " + targetGame.getName());
        }
    }

    public static GameMap getBestArena() {
        GameMap best = null;
        int maxPlayers = -1;
        for (GameMap gameMap : GameMap.getPlayableArenas(GameType.ALL)) {
            if (gameMap.canAddPlayer() && gameMap.getPlayerCount() > maxPlayers) {
                maxPlayers = gameMap.getPlayerCount();
                best = gameMap;
            }
        }
        return best;
    }

    /**
     * 添加待处理玩家
     */
    public static void addPendingPlayer(UUID uuid, String gameName) {
        BukkitTask oldTask = pendingTasks.remove(uuid);
        if (oldTask != null) {
            oldTask.cancel();
        }
        pendingPlayers.put(uuid, gameName);
        BukkitTask task = Bukkit.getScheduler().runTaskLater(SkyWarsReloaded.get(),
                () -> {
                    pendingPlayers.remove(uuid);
                    pendingTasks.remove(uuid);
                }, PENDING_TIMEOUT_TICKS);
        pendingTasks.put(uuid, task);
    }

    /**
     * 消费待处理玩家记录（玩家加入时调用）
     * @return 玩家对应的游戏名，不存在则返回 null
     */
    public static String consumePendingPlayer(UUID uuid) {
        BukkitTask task = pendingTasks.remove(uuid);
        if (task != null) {
            task.cancel();
        }
        return pendingPlayers.remove(uuid);
    }

    /**
     * 检查是否有待处理的玩家
     */
    public static boolean hasPendingPlayer(UUID uuid) {
        return pendingPlayers.containsKey(uuid);
    }
}
