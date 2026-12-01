package com.walrusone.skywarsreloaded.menus.playeroptions;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import com.walrusone.skywarsreloaded.utilities.Messaging;

public class GlassColorOption extends PlayerOption {
	private static ArrayList<PlayerOption> playerOptions = new ArrayList<>();
	
    private GlassColorOption(String color, String name, ItemStack item, int level, int cost, int position, int page, int menuSize) {
        this.item = item;
        this.level = level;
        this.cost = cost;
        this.key = color;
        this.name = name;
        this.position = position;
        this.page = page;
        this.menuSize = menuSize;
    }

	public static void loadPlayerOptions() {
    	playerOptions.clear();
        File glassFile = new File(SkyWarsReloaded.get().getDataFolder(), "glasscolors.yml");

		if (!glassFile.exists()) {
			if (SkyWarsReloaded.getNMS().getVersion() < 9) {
				SkyWarsReloaded.get().saveResource("glasscolors18.yml", false);
				File sf = new File(SkyWarsReloaded.get().getDataFolder(), "glasscolors18.yml");
				if (sf.exists()) {
					boolean result = sf.renameTo(new File(SkyWarsReloaded.get().getDataFolder(), "glasscolors.yml"));
					if (!result) {
						SkyWarsReloaded.get().getLogger().info("Failed to rename 1.8 Glasscolors File");
					}
				}
			} else {
				SkyWarsReloaded.get().saveResource("glasscolors.yml", false);
			}
		}

        if (glassFile.exists()) {
            FileConfiguration storage = YamlConfiguration.loadConfiguration(glassFile);

            if (storage.getConfigurationSection("colors") != null) {
            	for (String key: storage.getConfigurationSection("colors").getKeys(false)) {
                	String name = storage.getString("colors." + key + ".displayname");
                	String material = storage.getString("colors." + key + ".material");
                	int level = storage.getInt("colors." + key + ".level");
                	int cost = storage.getInt("colors." + key + ".cost");
                	int data = storage.getInt("colors." + key + ".datavalue");
                	int position = storage.getInt("colors." + key + ".position");
                	int page = storage.getInt("colors." + key + ".page");
                	int menuSize = storage.getInt("menuSize");
                	                	
                    Material mat = material == null ? null : Material.matchMaterial(material);
                	ItemStack itemStack;
					if (data == -1) {
						if (mat != null) {
							itemStack = new ItemStack(mat, 1);
							playerOptions.add(new GlassColorOption(key, name, itemStack, level, cost, position, page, menuSize));
						}
					} else {
						if (material == null) continue;
						itemStack = SkyWarsReloaded.getNMS().getColorItem(material, (byte) data);
						playerOptions.add(new GlassColorOption(key, name, itemStack, level, cost, position, page, menuSize));
					}
                	}
            	}
            }
        
        Collections.sort(playerOptions);
        migrateLegacyLayout(playerOptions, glassFile, "colors");
    }

	@Override
	public String getPermission() {
		return ("sw.glasscolor." + key);
	}

	@Override
	public String getMenuName() {
		return "menu.usecolor-menu-title";
	}
	
	@Override
	public String getUseLore() {
		return "menu.usecolor-setcolor";
	}

	@Override
	public String getPurchaseMessage() {
		return new Messaging.MessageFormatter().setVariable("cost", "" + cost)
				.setVariable("item", name).format("menu.purchase-glass");
	}

	@Override
	public String getUseMessage() {
		return new Messaging.MessageFormatter().setVariable("color", name).format("menu.usecolor-playermsg");
	}
	
	@Override
	public void setEffect(PlayerStat stat) {
		 stat.setGlassColor(key);	
	}

    static PlayerOption getPlayerOptionByName(String name) {
    	for (PlayerOption pOption: playerOptions) {
    		if (ChatColor.stripColor(ChatColor.translateAlternateColorCodes('&', pOption.getName())).equalsIgnoreCase(ChatColor.stripColor(name))) {
    			return pOption;
    		}
    	}
        return null;
    }
    
    public static PlayerOption getPlayerOptionByKey(String key) {
    	for (PlayerOption pOption: playerOptions) {
    		if (pOption.getKey().equalsIgnoreCase(key)) {
    			return pOption;
    		}
    	}
        return null;
    }
    
    static ArrayList<PlayerOption> getPlayerOptions() {
    	return playerOptions;
    }

}
