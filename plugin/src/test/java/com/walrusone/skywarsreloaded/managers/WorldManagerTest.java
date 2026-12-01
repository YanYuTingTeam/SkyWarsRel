package com.walrusone.skywarsreloaded.managers;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.api.NMS;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class WorldManagerTest {
    @Rule
    public final TemporaryFolder files = new TemporaryFolder();

    @Test
    public void copiesWorldDataWithoutReusingItsSessionOrWorldId() throws Exception {
        Path template = files.newFolder("template").toPath();
        Path region = Files.createDirectory(template.resolve("region"));
        byte[] regionData = {1, 2, 3};
        Files.write(region.resolve("r.0.0.mca"), regionData);
        Files.write(template.resolve("level.dat"), new byte[]{4});
        Files.write(template.resolve("uid.dat"), new byte[]{5});
        Files.write(template.resolve("session.lock"), new byte[]{6});
        Path target = files.getRoot().toPath().resolve("live");

        WorldManager.copyTree(template, target);

        assertArrayEquals(regionData, Files.readAllBytes(target.resolve("region/r.0.0.mca")));
        assertArrayEquals(new byte[]{4}, Files.readAllBytes(target.resolve("level.dat")));
        assertFalse(Files.exists(target.resolve("uid.dat")));
        assertFalse(Files.exists(target.resolve("session.lock")));
    }

    @Test
    public void removesPartialWorldBeforeRetryingCopy() throws Exception {
        Path target = files.newFolder("live").toPath();
        Path region = Files.createDirectory(target.resolve("region"));
        Files.write(region.resolve("incomplete.mca"), new byte[]{1});

        WorldManager.deleteTree(target);
        WorldManager.deleteTree(target);

        assertFalse(Files.exists(target));
    }

    @Test
    public void keepsLiveFilesAndLogsOnceUntilUnloadSucceeds() throws Exception {
        Path dataFolder = files.newFolder("plugin").toPath();
        Path worlds = files.newFolder("worlds").toPath();
        Path template = Files.createDirectories(dataFolder.resolve("maps/arena"));
        Path live = Files.createDirectory(worlds.resolve("arena"));
        byte[] templateData = {1};
        byte[] liveData = {2};
        Files.write(template.resolve("level.dat"), templateData);
        Files.write(live.resolve("level.dat"), liveData);

        Field serverField = accessibleField(Bukkit.class, "server");
        Field pluginField = accessibleField(SkyWarsReloaded.class, "instance");
        Object oldServer = serverField.get(null);
        Object oldPlugin = pluginField.get(null);
        Server server = mock(Server.class);
        SkyWarsReloaded plugin = mock(SkyWarsReloaded.class);
        Logger logger = mock(Logger.class);
        World oldWorld = mock(World.class);
        World newWorld = mock(World.class);
        AtomicReference<World> currentWorld = new AtomicReference<>(oldWorld);
        when(plugin.getLogger()).thenReturn(logger);
        when(server.getWorldContainer()).thenReturn(worlds.toFile());
        when(server.getWorld("arena")).thenAnswer(invocation -> currentWorld.get());
        when(server.unloadWorld(oldWorld, false)).thenReturn(false, false).thenAnswer(invocation -> {
            currentWorld.set(null);
            return true;
        });
        when(server.createWorld(any(WorldCreator.class))).thenAnswer(invocation -> {
            currentWorld.set(newWorld);
            return newWorld;
        });

        try {
            serverField.set(null, server);
            pluginField.set(null, plugin);
            accessibleField(JavaPlugin.class, "dataFolder").set(plugin, dataFolder.toFile());
            accessibleField(SkyWarsReloaded.class, "nmsHandler").set(plugin, mock(NMS.class));
            WorldManager manager = new WorldManager();

            assertNull(manager.loadWorldFromTemplate("arena", World.Environment.NORMAL));
            assertNull(manager.loadWorldFromTemplate("arena", World.Environment.NORMAL));
            assertArrayEquals(liveData, Files.readAllBytes(live.resolve("level.dat")));
            verify(logger).severe("Failed to unload world arena: Bukkit refused to unload the world");

            assertSame(newWorld, manager.loadWorldFromTemplate("arena", World.Environment.NORMAL));
            assertArrayEquals(templateData, Files.readAllBytes(live.resolve("level.dat")));
        } finally {
            serverField.set(null, oldServer);
            pluginField.set(null, oldPlugin);
        }
    }

    private Field accessibleField(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
