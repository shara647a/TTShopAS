package com.marz.customshop;

import com.marz.customshop.commands.ShopCommand;
import com.marz.customshop.config.EconomyHook;
import com.marz.customshop.config.ShopConfigManager;
import com.marz.customshop.gui.ShopGuiManager;
import com.marz.customshop.listeners.ShopListener;
import org.bukkit.plugin.java.JavaPlugin;

public class CustomShopPlugin extends JavaPlugin {

    private EconomyHook economyHook;
    private ShopConfigManager configManager;
    private ShopGuiManager guiManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.economyHook = new EconomyHook(this);
        this.economyHook.hook();

        this.configManager = new ShopConfigManager(this);
        this.configManager.load();

        this.guiManager = new ShopGuiManager(configManager, economyHook);

        ShopCommand cmd = new ShopCommand(configManager, guiManager);
        if (getCommand("shop") != null) getCommand("shop").setExecutor(cmd);
        if (getCommand("sell") != null) getCommand("sell").setExecutor(cmd);

        getServer().getPluginManager().registerEvents(
                new ShopListener(this, configManager, economyHook, guiManager),
                this
        );
    }

    @Override
    public void onDisable() {
        saveConfig();
    }
}
