package com.walrusone.skywarsreloaded.game;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.managers.MatchManager;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

public class GameQueueTest {
    @Test
    public void resetAndRemovalCancelScheduledTeleportsBeforeSlotReuse() throws Exception {
        Field serverField = field(Bukkit.class, "server");
        Field pluginField = field(SkyWarsReloaded.class, "instance");
        Field managerField = field(MatchManager.class, "instance");
        Object previousServer = serverField.get(null);
        Object previousPlugin = pluginField.get(null);
        Object previousManager = managerField.get(null);

        Server server = mock(Server.class);
        SkyWarsReloaded plugin = mock(SkyWarsReloaded.class);
        MatchManager manager = mock(MatchManager.class);
        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        List<Runnable> callbacks = new ArrayList<>();
        List<BukkitTask> tasks = new ArrayList<>();
        when(server.getScheduler()).thenReturn(scheduler);
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), eq(2L))).thenAnswer(invocation -> {
            callbacks.add(invocation.getArgument(1));
            BukkitTask task = mock(BukkitTask.class);
            tasks.add(task);
            return task;
        });

        try {
            serverField.set(null, server);
            pluginField.set(null, plugin);
            managerField.set(null, manager);
            field(JavaPlugin.class, "isEnabled").set(plugin, true);

            GameMap map = mock(GameMap.class);
            GameQueue queue = new GameQueue(map);
            PlayerCard slot = mock(PlayerCard.class);
            queue.add(slot);
            queue.clear();
            verify(tasks.get(0)).cancel();

            queue.add(slot);
            queue.remove(slot);
            verify(tasks.get(1)).cancel();

            queue.add(slot);
            queue.add(slot);
            assertEquals(3, callbacks.size());
            callbacks.get(2).run();
            verify(manager).teleportToArena(map, slot);
            verifyNoMoreInteractions(manager);
            assertFalse(queue.hasPendingPlayers());
        } finally {
            serverField.set(null, previousServer);
            pluginField.set(null, previousPlugin);
            managerField.set(null, previousManager);
        }
    }

    private Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
