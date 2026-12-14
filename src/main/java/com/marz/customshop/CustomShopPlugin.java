package com.marz.customshop;

import com.marz.customshop.commands.ShopCommand;
import com.marz.customshop.config.EconomyHook;
import com.marz.customshop.config.ShopConfigManager;
import com.marz.customshop.gui.ShopGuiManager;
import com.marz.customshop.listeners.ShopListener;
import org.bukkit.plugin.java.JavaPlugin;

public class CustomShopPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        saveDefaultConfig();

        EconomyHook economyHook = new EconomyHook(this);
        economyHook.hook();

        ShopConfigManager configManager = new ShopConfigManager(this);
        configManager.load();

        ShopGuiManager guiManager = new ShopGuiManager(configManager, economyHook);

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
