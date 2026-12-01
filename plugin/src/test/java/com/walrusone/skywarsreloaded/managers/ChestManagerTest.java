package com.walrusone.skywarsreloaded.managers;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.enums.ChestType;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.reflect.Field;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ChestManagerTest {
    @Rule
    public final TemporaryFolder dataFolder = new TemporaryFolder();

    @Test
    public void crateEditorPersistsToCratesFileOnly() throws Exception {
        for (ChestType type : ChestType.values()) {
            dataFolder.newFile(type.getFileName());
        }
        File crateFile = new File(dataFolder.getRoot(), "crates.yml");
        File chestFile = new File(dataFolder.getRoot(), "chest.yml");
        Field serverField = Bukkit.class.getDeclaredField("server");
        Field pluginField = SkyWarsReloaded.class.getDeclaredField("instance");
        serverField.setAccessible(true);
        pluginField.setAccessible(true);
        Object previousServer = serverField.get(null);
        Object previousPlugin = pluginField.get(null);

        Server server = mock(Server.class);
        SkyWarsReloaded plugin = mock(SkyWarsReloaded.class);
        Player player = mock(Player.class);
        Inventory editor = mock(Inventory.class);
        when(server.createInventory(null, 54, "crates.yml 100")).thenReturn(editor);
        when(editor.getContents()).thenReturn(new ItemStack[54]);

        try {
            serverField.set(null, server);
            pluginField.set(null, plugin);
            setDataFolder(plugin);
            ChestManager chests = new ChestManager();
            chests.editChest(ChestType.CRATE, 100, player);
            verify(player).openInventory(editor);
            chests.saveEditor(editor);

            YamlConfiguration crates = YamlConfiguration.loadConfiguration(crateFile);
            assertNotNull(crates.getList("chestItems.100.items"));
            assertEquals(Collections.emptyList(), crates.getList("chestItems.100.items"));
            assertFalse(YamlConfiguration.loadConfiguration(chestFile).contains("chestItems.100"));
        } finally {
            serverField.set(null, previousServer);
            pluginField.set(null, previousPlugin);
        }
    }

    private void setDataFolder(SkyWarsReloaded plugin) throws ReflectiveOperationException {
        Field folder = org.bukkit.plugin.java.JavaPlugin.class.getDeclaredField("dataFolder");
        folder.setAccessible(true);
        folder.set(plugin, dataFolder.getRoot());
    }
}
