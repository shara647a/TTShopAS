package com.marz.customshop.commands;

import com.marz.customshop.config.ShopConfigManager;
import com.marz.customshop.gui.ShopGuiManager;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public class ShopCommand implements CommandExecutor {

    private final ShopConfigManager config;
    private final ShopGuiManager gui;

    public ShopCommand(ShopConfigManager config, ShopGuiManager gui) {
        this.config = config;
        this.gui = gui;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("shop")) {
            if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
                if (!sender.isOp()) {
                    sender.sendMessage("Bạn không có quyền.");
                    return true;
                }
                config.load();
                sender.sendMessage("Đã tải lại shop.yml.");
                return true;
            }
            if (!(sender instanceof Player player)) return true;
            gui.openMainShop(player);
            return true;
        }

        if (command.getName().equalsIgnoreCase("sell")) {
            if (!(sender instanceof Player player)) return true;
            if (args.length > 0 && args[0].equalsIgnoreCase("all")) {
                gui.executeSellAll(player, false);
                return true;
            }
            gui.openSellGui(player);
            return true;
        }

        return false;
    }
}
