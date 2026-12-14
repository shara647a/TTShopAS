package com.marz.customshop.config;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;

public class EconomyHook {

    private final JavaPlugin plugin;
    private Economy economy;

    public EconomyHook(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void hook() {
        if (plugin.getServer().getPluginManager().getPlugin("Vault") == null) {
            plugin.getLogger().warning("Khong tim thay Vault, dung so du du phong trong config.yml.");
            return;
        }
        RegisteredServiceProvider<Economy> rsp = plugin.getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            plugin.getLogger().warning("Chua co plugin kinh te dang ky Economy voi Vault.");
            return;
        }
        this.economy = rsp.getProvider();
        plugin.getLogger().info("Da ket noi Vault Economy: " + economy.getName());
    }

    public boolean isVaultConnected() {
        return economy != null;
    }

    public double getBalance(Player player) {
        if (economy != null) {
            return economy.getBalance(player);
        }
        return plugin.getConfig().getDouble("fallback-balances." + player.getUniqueId(), 1000.0);
    }

    public void deposit(Player player, double amount) {
        if (amount <= 0) return;
        if (economy != null) {
            economy.depositPlayer(player, amount);
            return;
        }
        FileConfiguration cfg = plugin.getConfig();
        UUID uuid = player.getUniqueId();
        cfg.set("fallback-balances." + uuid, cfg.getDouble("fallback-balances." + uuid, 1000.0) + amount);
        plugin.saveConfig();
    }

    public boolean withdraw(Player player, double amount) {
        if (amount <= 0) return true;
        if (economy != null) {
            if (!economy.has(player, amount)) return false;
            return economy.withdrawPlayer(player, amount).transactionSuccess();
        }
        FileConfiguration cfg = plugin.getConfig();
        UUID uuid = player.getUniqueId();
        double bal = cfg.getDouble("fallback-balances." + uuid, 1000.0);
        if (bal < amount) return false;
        cfg.set("fallback-balances." + uuid, bal - amount);
        plugin.saveConfig();
        return true;
    }
}
