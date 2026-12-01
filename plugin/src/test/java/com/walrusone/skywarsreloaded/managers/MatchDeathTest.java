package com.walrusone.skywarsreloaded.managers;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.api.NMS;
import com.walrusone.skywarsreloaded.config.Config;
import com.walrusone.skywarsreloaded.database.DataStorage;
import com.walrusone.skywarsreloaded.enums.MatchState;
import com.walrusone.skywarsreloaded.game.GameBoard;
import com.walrusone.skywarsreloaded.game.GameMap;
import com.walrusone.skywarsreloaded.game.PlayerCard;
import com.walrusone.skywarsreloaded.game.TeamCard;
import com.walrusone.skywarsreloaded.listeners.PlayerDeathListener;
import com.walrusone.skywarsreloaded.utilities.Messaging;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class MatchDeathTest {
    @Rule
    public TemporaryFolder pluginDirectory = new TemporaryFolder();

    @Test
    public void twoDeathEventsSettleAsADrawAndCannotRespawnAReplacedSession() throws Exception {
        Field bukkitServer = field(Bukkit.class, "server");
        Field pluginInstance = field(SkyWarsReloaded.class, "instance");
        Field managerInstance = field(MatchManager.class, "instance");
        Field arenas = field(GameMap.class, "arenas");
        Field dataStorage = field(DataStorage.class, "instance");
        Object previousServer = bukkitServer.get(null);
        Object previousPlugin = pluginInstance.get(null);
        Object previousManager = managerInstance.get(null);
        Object previousStorage = dataStorage.get(null);
        @SuppressWarnings("unchecked")
        List<GameMap> gameMaps = (List<GameMap>) arenas.get(null);
        List<GameMap> previousArenas = new ArrayList<>(gameMaps);
        @SuppressWarnings("unchecked")
        Map<String, PlayerStat> stats = (Map<String, PlayerStat>) field(PlayerStat.class, "players").get(null);

        SkyWarsReloaded plugin = mock(SkyWarsReloaded.class);
        Server server = mock(Server.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        Map<Long, List<Runnable>> tasks = new HashMap<>();
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), anyLong())).thenAnswer(invocation -> {
            tasks.computeIfAbsent(invocation.getArgument(2), delay -> new ArrayList<>())
                    .add(invocation.getArgument(1));
            return mock(BukkitTask.class);
        });
        byte[] messages = "game:\n  draw: 'SkyWars draw'\n".getBytes(StandardCharsets.UTF_8);
        when(plugin.getResource("messages.yml")).thenAnswer(invocation -> new ByteArrayInputStream(messages));
        NMS nms = mock(NMS.class);
        DataStorage storage = mock(DataStorage.class);
        World world = mock(World.class);
        Player first = player(server, world);
        Player second = player(server, world);
        PlayerStat firstStats = mock(PlayerStat.class);
        PlayerStat secondStats = mock(PlayerStat.class);
        when(firstStats.isInitialized()).thenReturn(true);
        when(secondStats.isInitialized()).thenReturn(true);
        GameMap arena = arena(world, first, second);
        try {
            bukkitServer.set(null, server);
            pluginInstance.set(null, plugin);
            managerInstance.set(null, new MatchManager());
            gameMaps.clear();
            gameMaps.add(arena);
            dataStorage.set(null, storage);
            field(JavaPlugin.class, "isEnabled").set(plugin, true);
            field(JavaPlugin.class, "server").set(plugin, server);
            field(JavaPlugin.class, "dataFolder").set(plugin, pluginDirectory.getRoot());
            field(SkyWarsReloaded.class, "pom").set(plugin, mock(PlayerOptionsManager.class));
            field(SkyWarsReloaded.class, "config").set(plugin, mock(Config.class));
            field(SkyWarsReloaded.class, "messaging").set(plugin, new Messaging(plugin));
            field(SkyWarsReloaded.class, "nmsHandler").set(plugin, nms);
            stats.put(first.getUniqueId().toString(), firstStats);
            stats.put(second.getUniqueId().toString(), secondStats);

            PlayerDeathListener listener = new PlayerDeathListener();
            listener.onDeath(new PlayerDeathEvent(first, new ArrayList<>(), 0, "first"));
            assertEquals(MatchState.PLAYING, arena.getMatchState());
            listener.onDeath(new PlayerDeathEvent(second, new ArrayList<>(), 0, "second"));
            assertEquals(MatchState.PLAYING, arena.getMatchState());
            assertEquals(1, tasks.get(1L).size());
            assertEquals(2, tasks.get(3L).size());
            verify(firstStats).setDeaths(1);
            verify(secondStats).setDeaths(1);

            tasks.get(1L).get(0).run();
            assertEquals(MatchState.ENDING, arena.getMatchState());
            verify(firstStats, never()).setWins(anyInt());
            verify(secondStats, never()).setWins(anyInt());
            verify(firstStats, never()).setElo(anyInt());
            verify(secondStats, never()).setElo(anyInt());
            verify(first).sendMessage("SkyWars draw");
            verify(second).sendMessage("SkyWars draw");

            UUID originalId = first.getUniqueId();
            Player replacement = mock(Player.class);
            when(replacement.getUniqueId()).thenReturn(originalId);
            when(server.getPlayer(originalId)).thenReturn(replacement);
            when(second.isOnline()).thenReturn(false);
            tasks.get(3L).forEach(Runnable::run);
            verifyNoInteractions(nms);
            assertTrue(arena.getSpectators().isEmpty());
        } finally {
            stats.remove(first.getUniqueId().toString());
            stats.remove(second.getUniqueId().toString());
            bukkitServer.set(null, previousServer);
            pluginInstance.set(null, previousPlugin);
            managerInstance.set(null, previousManager);
            gameMaps.clear();
            gameMaps.addAll(previousArenas);
            dataStorage.set(null, previousStorage);
        }
    }

    private GameMap arena(World world, Player first, Player second) {
        GameMap arena = mock(GameMap.class);
        AtomicReference<MatchState> state = new AtomicReference<>(MatchState.PLAYING);
        when(arena.getMatchState()).thenAnswer(invocation -> state.get());
        org.mockito.Mockito.doAnswer(invocation -> {
            state.set(invocation.getArgument(0));
            return null;
        }).when(arena).setMatchState(any(MatchState.class));
        when(arena.getCurrentWorld()).thenReturn(world);
        GameBoard board = mock(GameBoard.class);
        when(arena.getGameBoard()).thenReturn(board);
        when(arena.getEvents()).thenReturn(new ArrayList<>());
        when(arena.getSpectators()).thenReturn(new ArrayList<>());
        when(arena.getAllPlayers()).thenReturn(new ArrayList<>(Arrays.asList(first, second)));
        ArrayList<UUID> firstDead = team(arena, first);
        ArrayList<UUID> secondDead = team(arena, second);
        when(arena.getTeamsleft()).thenAnswer(invocation -> (firstDead.isEmpty() ? 1 : 0) + (secondDead.isEmpty() ? 1 : 0));
        when(arena.mapContainsDead(any(UUID.class))).thenAnswer(invocation ->
                firstDead.contains(invocation.getArgument(0)) || secondDead.contains(invocation.getArgument(0)));
        return arena;
    }

    private ArrayList<UUID> team(GameMap arena, Player player) {
        TeamCard team = mock(TeamCard.class);
        when(arena.getTeamCard(player)).thenReturn(team);
        PlayerCard card = mock(PlayerCard.class);
        when(arena.getPlayerCard(player)).thenReturn(card);
        ArrayList<UUID> dead = new ArrayList<>();
        when(team.getDead()).thenReturn(dead);
        when(team.isElmininated()).thenAnswer(invocation -> !dead.isEmpty());
        return dead;
    }

    private Player player(Server server, World world) {
        Player player = mock(Player.class);
        UUID uuid = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(uuid);
        when(player.getName()).thenReturn(uuid.toString());
        when(player.getWorld()).thenReturn(world);
        when(player.isOnline()).thenReturn(true);
        when(player.isDead()).thenReturn(true);
        PlayerInventory inventory = mock(PlayerInventory.class);
        when(player.getInventory()).thenReturn(inventory);
        when(server.getPlayer(uuid)).thenReturn(player);
        return player;
    }

    private Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
