package com.walrusone.skywarsreloaded.menus.playeroptions;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;

import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import com.walrusone.skywarsreloaded.utilities.Messaging;

public class KillSoundOption extends PlayerOption {

	private static ArrayList<PlayerOption> playerOptions = new ArrayList<>();
	private String sound;
    private float volume;
    private float pitch;
    private boolean customSound;
    
    private KillSoundOption(String key, String sound, String displayname, int level, int cost, float volume, float pitch, Material material, boolean customSound, int position, int page, int menuSize) {
        this.level = level;
        this.cost = cost;
        this.key = key;
        this.sound = sound;
        this.name = displayname;
        this.customSound = customSound;
        this.item = new ItemStack(material, 1);
        this.volume = volume;
        this.pitch = pitch;
        this.position = position;
        this.page = page;
        this.menuSize = menuSize;
    }

    private static void saveKillFile(String filename) {
		SkyWarsReloaded.get().saveResource(filename, false);
		File sf = new File(SkyWarsReloaded.get().getDataFolder(), filename);
		if (sf.exists()) {
			boolean result = sf.renameTo(new File(SkyWarsReloaded.get().getDataFolder(), "killsounds.yml"));
			if (!result) {
				SkyWarsReloaded.get().getLogger().info("Failed to rename Killsounds File");
			}
		}
    }

    public static void loadPlayerOptions() {
    	playerOptions.clear();
        File soundFile = new File(SkyWarsReloaded.get().getDataFolder(), "killsounds.yml");

        if (!soundFile.exists()) {
        	if (SkyWarsReloaded.getNMS().getVersion() < 9) {
        		saveKillFile("killsounds18.yml");
			} else if (SkyWarsReloaded.getNMS().getVersion() < 13 && SkyWarsReloaded.getNMS().getVersion() > 8) {
				saveKillFile("killsounds112.yml");
        	} else {
            	SkyWarsReloaded.get().saveResource("killsounds.yml", false);
        	}
        }

        if (soundFile.exists()) {
            FileConfiguration storage = YamlConfiguration.loadConfiguration(soundFile);

            if (storage.getConfigurationSection("sounds") != null) {
            	for (String key: storage.getConfigurationSection("sounds").getKeys(false)) {
            		String sound = storage.getString("sounds." + key + ".sound");
                	String name = storage.getString("sounds." + key + ".displayName");
                	int volume = storage.getInt("sounds." + key + ".volume");
                	int pitch = storage.getInt("sounds." + key + ".pitch");
                	String material = storage.getString("sounds." + key + ".icon");
                	int level = storage.getInt("sounds." + key + ".level");
                	int cost = storage.getInt("sounds." + key + ".cost");
                	boolean isCustom = storage.getBoolean("sounds." + key + ".isCustomSound");
                	int position = storage.getInt("sounds." + key + ".position");
                	int page = storage.getInt("sounds." + key + ".page");
                	int menuSize = storage.getInt("menuSize");
                	
                    Material mat = material == null ? null : Material.matchMaterial(material);
                	if (mat != null) {
                		if (!isCustom) {
                			try {
                				@SuppressWarnings("unused") Sound s = Sound.valueOf(sound);
               					playerOptions.add(new KillSoundOption(key, sound, name, level, cost, volume, pitch, mat, false, position, page, menuSize));
                			} catch (IllegalArgumentException e) {
                				SkyWarsReloaded.get().getServer().getLogger().info(sound + " is not a valid sound in killsounds.yml");
                			}
                		} else {
                			playerOptions.add(new KillSoundOption(key, sound, name, level, cost, volume, pitch, mat, true, position, page, menuSize));
                		}
                			
                    } else {
                    	SkyWarsReloaded.get().getServer().getLogger().info(material + " is not a valid Material in killsounds.yml");
                    }
            	}
            }
        }
        
        Collections.sort(playerOptions);
        migrateLegacyLayout(playerOptions, soundFile, "sounds");
    }
   
    public String getSound() {
        return sound;
    }
    
	public void playSound(Location loc) {
		if (SkyWarsReloaded.get().getConfig().getBoolean("soundsEnabled", true)) {
			SkyWarsReloaded.getNMS().playGameSound(loc, sound, volume, pitch, customSound);
		}
	}

	@Override
	public String getPermission() {
		return ("sw.killsound." + key);
	}

	@Override
	public String getMenuName() {
		return "menu.usekill-menu-title";
	}

	@Override
	public String getPurchaseMessage() {
		return new Messaging.MessageFormatter().setVariable("cost", "" + cost)
					.setVariable("item", name).format("menu.purchase-killsound");
	}

	@Override
	public String getUseMessage() {
		return new Messaging.MessageFormatter().setVariable("sound", name).format("menu.usekill-playermsg");
	}

	@Override
	public void setEffect(PlayerStat stat) {
		stat.setKillSound(key);
	}

	@Override
	public String getUseLore() {
		return "menu.usekill-setsound";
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
