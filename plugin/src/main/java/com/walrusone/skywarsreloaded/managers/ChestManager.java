package com.walrusone.skywarsreloaded.managers;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.enums.ChestType;
import com.walrusone.skywarsreloaded.enums.Vote;
import com.walrusone.skywarsreloaded.utilities.Util;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class ChestManager {
    private final Map<ChestType, Map<Integer, Inventory>> lootTables = new EnumMap<>(ChestType.class);
    private final Random random = new Random();

    public ChestManager() {
        for (ChestType type : ChestType.values()) {
            Map<Integer, Inventory> loot = new HashMap<>();
            load(loot, type.getFileName());
            lootTables.put(type, loot);
        }
    }

    public void addItems(List<ItemStack> items, ChestType type, int percent) {
        Inventory inventory = getEditor(type, percent);
        for (ItemStack item : items) {
            inventory.addItem(item.clone());
        }
        save(type);
    }

    private void load(Map<Integer, Inventory> loot, String fileName) {
        File chestFile = new File(SkyWarsReloaded.get().getDataFolder(), fileName);
        if (!chestFile.exists()) {
            SkyWarsReloaded.get().saveResource(fileName, false);
        }
        ConfigurationSection items = YamlConfiguration.loadConfiguration(chestFile).getConfigurationSection("chestItems");
        if (items == null) {
            return;
        }
        for (String key : items.getKeys(false)) {
            if (!Util.get().isInteger(key)) {
                continue;
            }
            List<?> entries = items.getList(key + ".items");
            if (entries == null) {
                SkyWarsReloaded.get().getLogger().warning("Invalid chest loot list in " + fileName + " for " + key);
                continue;
            }
            int percent = Integer.parseInt(key);
            Inventory editor = loot.computeIfAbsent(percent, p -> Bukkit.createInventory(null, 54, fileName + " " + p));
            for (Object entry : entries) {
                if (entry instanceof ItemStack && ((ItemStack) entry).getType() != Material.AIR) {
                    editor.addItem(((ItemStack) entry).clone());
                }
            }
        }
    }

    public void saveEditor(Inventory closed) {
        for (ChestType type : ChestType.values()) {
            for (Inventory editor : lootTables.get(type).values()) {
                if (closed == editor) {
                    save(type);
                    return;
                }
            }
        }
    }

    private void save(ChestType type) {
        String fileName = type.getFileName();
        File chestFile = new File(SkyWarsReloaded.get().getDataFolder(), fileName);
        try {
            FileConfiguration storage = YamlConfiguration.loadConfiguration(chestFile);
            for (Map.Entry<Integer, Inventory> entry : lootTables.get(type).entrySet()) {
                List<ItemStack> items = new ArrayList<>();
                for (ItemStack item : entry.getValue().getContents()) {
                    if (item != null && item.getType() != Material.AIR) {
                        items.add(item);
                    }
                }
                storage.set("chestItems." + entry.getKey() + ".items", items);
            }
            storage.save(chestFile);
        } catch (IOException exception) {
            SkyWarsReloaded.get().getLogger().warning("Failed to save " + fileName + ": " + exception.getMessage());
        }
    }

    public void populateChest(Object chest, Vote vote, boolean center) {
        Inventory inventory;
        int maxItems;
        if (chest instanceof DoubleChest) {
            inventory = ((DoubleChest) chest).getInventory();
            maxItems = SkyWarsReloaded.getCfg().getMaxDoubleChest();
        } else if (chest instanceof Chest) {
            inventory = ((Chest) chest).getInventory();
            maxItems = SkyWarsReloaded.getCfg().getMaxChest();
        } else {
            return;
        }

        if (vote == Vote.CHESTOP) {
            fillInventory(inventory, maxItems, center ? ChestType.OPCENTER : ChestType.OP);
        } else if (vote == Vote.CHESTBASIC) {
            fillInventory(inventory, maxItems, center ? ChestType.BASICCENTER : ChestType.BASIC);
        } else if (vote == Vote.CHESTNORMAL) {
            fillInventory(inventory, maxItems, center ? ChestType.NORMALCENTER : ChestType.NORMAL);
        } else if (inventory != null) {
            inventory.clear();
        }
    }

    public void fillCrate(Inventory inventory, int max) {
        fillInventory(inventory, max, ChestType.CRATE);
    }

    private void fillInventory(Inventory inventory, int max, ChestType type) {
        if (inventory == null) {
            return;
        }
        inventory.clear();
        int maxCount = Math.max(0, Math.min(max, inventory.getSize()));
        int minCount = Math.min(maxCount, Math.max(8, (int) (maxCount * 0.7)));
        int targetCount = random.nextInt(maxCount - minCount + 1) + minCount;
        List<ItemStack> candidates = new ArrayList<>();
        for (Map.Entry<Integer, Inventory> tier : lootTables.get(type).entrySet()) {
            for (ItemStack item : tier.getValue()) {
                if (item != null && item.getType() != Material.AIR && random.nextInt(100) < tier.getKey()) {
                    candidates.add(item);
                }
            }
        }

        List<Integer> slots = new ArrayList<>();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            slots.add(slot);
        }
        Collections.shuffle(slots, random);
        Collections.shuffle(candidates, random);
        int count = Math.min(targetCount, candidates.size());
        boolean repeat = SkyWarsReloaded.getCfg().chestRepeatEnabled();
        Set<Material> used = EnumSet.noneOf(Material.class);
        for (int i = 0; i < count; i++) {
            ItemStack item = candidates.get(i);
            if (repeat || used.add(item.getType())) {
                inventory.setItem(slots.get(i), item.clone());
            }
        }
    }

    public void editChest(ChestType type, int percent, Player player) {
        player.openInventory(getEditor(type, percent));
    }

    private Inventory getEditor(ChestType type, int percent) {
        return lootTables.get(type).computeIfAbsent(percent,
                p -> Bukkit.createInventory(null, 54, type.getFileName() + " " + p));
    }
}
