package com.walrusone.skywarsreloaded.menus.playeroptions;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import com.walrusone.skywarsreloaded.managers.PlayerStat;

import javax.annotation.Nonnull;
import java.io.File;
import java.io.IOException;
import java.util.List;

public abstract class PlayerOption implements Comparable<PlayerOption> {
		private static final int[] LEGACY_LAYOUT = {0, 2, 4, 6, 8, 9, 11, 13, 15, 17, 18, 20, 22, 24, 26,
				27, 29, 31, 33, 35, 36, 38, 40, 42, 44, 45, 47, 49, 51, 53};
		protected ItemStack item;
		protected int level;
		protected int cost;
		protected String key;
		protected String name;
		protected int position;
		protected int page;
		protected int menuSize;
	    
	    public abstract String getPermission();
	    public abstract String getMenuName();
	    public abstract String getPurchaseMessage();
	    public abstract String getUseMessage();
	    public abstract void setEffect(PlayerStat stat);
	    public abstract String getUseLore();

	    static void migrateLegacyLayout(List<PlayerOption> options, File file, String section) {
	        if (options.stream().noneMatch(option -> option.getPage() < 1)) {
	            return;
	        }
	        YamlConfiguration storage = YamlConfiguration.loadConfiguration(file);
	        storage.set("menuSize", 45);
	        for (int i = 0; i < options.size(); i++) {
	            PlayerOption option = options.get(i);
	            int placement = LEGACY_LAYOUT[i % LEGACY_LAYOUT.length];
	            option.setPosition(placement % 45);
	            option.setPage(1 + placement / 45 + 2 * (i / LEGACY_LAYOUT.length));
	            option.setMenuSize(45);
	            String optionPath = section + "." + option.getKey();
	            storage.set(optionPath + ".position", option.getPosition());
	            storage.set(optionPath + ".page", option.getPage());
	        }
	        try {
	            storage.save(file);
	        } catch (IOException e) {
	            e.printStackTrace();
	        }
	    }
	    
	    public ItemStack getItem() {
	        return item;
	    }

	    public int getLevel() {
	        return level;
	    }
	    
	    public String getKey() {
	        return key;
	    }
	    
	    public String getName() {
	    	return name;
	    }
	    
	    public int getCost() {
	    	return cost;
	    }
	    
	    public int getPosition() {
	    	return position;
	    }
	    
	    public void setPosition(int x) {
	    	position = x;
	    }
	    
	    public int getPage() {
	    	return page;
	    }
	    
	    public void setPage(int x) {
	    	page = x;
	    }
	    
	    public int getMenuSize() {
	    	return menuSize;
	    }
	    
	    public void setMenuSize(int x) {
	    	menuSize = x;
	    }
	    
		@Override
		public int compareTo(@Nonnull PlayerOption o) {
			return Integer.compare(this.level, o.level);
		}
		
	    
}
