package com.marz.shopsell;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public class ShopAndSellPlugin extends JavaPlugin implements Listener {

    private static final Component SHOP_TITLE = Component.text("Cua Hang & Sell", NamedTextColor.DARK_GREEN);

    // Bang gia mau: Material -> [Gia mua, Gia ban]
    private final Map<Material, double[]> priceTable = Map.of(
            Material.DIAMOND, new double[]{100.0, 60.0},
            Material.IRON_INGOT, new double[]{20.0, 12.0},
            Material.COOKED_BEEF, new double[]{10.0, 5.0}
    );

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("ShopAndSell da bat thanh cong tren Paper 26.2!");
    }

    @Override
    public void onDisable() {
        saveConfig();
    }

    private double getBalance(UUID uuid) {
        FileConfiguration cfg = getConfig();
        if (!cfg.contains("balances." + uuid)) {
            cfg.set("balances." + uuid, 500.0);
            saveConfig();
        }
        return cfg.getDouble("balances." + uuid);
    }

    private void setBalance(UUID uuid, double amount) {
        getConfig().set("balances." + uuid, Math.max(0.0, amount));
        saveConfig();
    }

    private void openShop(Player player) {
        Inventory inv = Bukkit.createInventory(player, 27, SHOP_TITLE);
        int slot = 10;

        for (Map.Entry<Material, double[]> entry : priceTable.entrySet()) {
            Material mat = entry.getKey();
            double buyPrice = entry.getValue()[0];
            double sellPrice = entry.getValue()[1];

            ItemStack item = new ItemStack(mat, 1);
            ItemMeta meta = item.getItemMeta();
            meta.lore(List.of(
                    Component.text("Chuot trai: Mua (" + buyPrice + "$)", NamedTextColor.GREEN),
                    Component.text("Chuot phai: Ban (" + sellPrice + "$)", NamedTextColor.GOLD)
            ));
            item.setItemMeta(meta);
            inv.setItem(slot, item);
            slot += 2;
        }

        player.openInventory(inv);
    }

    @EventHandler
    public void onShopClick(InventoryClickEvent event) {
        if (!event.getView().title().equals(SHOP_TITLE)) {
            return;
        }
        event.setCancelled(true);

        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) {
            return;
        }

        double[] prices = priceTable.get(clicked.getType());
        if (prices == null) {
            return;
        }

        UUID uuid = player.getUniqueId();
        double balance = getBalance(uuid);

        if (event.isLeftClick()) {
            double buyPrice = prices[0];
            if (balance < buyPrice) {
                player.sendMessage(Component.text("Ban khong du tien! So du: " + balance + "$", NamedTextColor.RED));
                return;
            }
            setBalance(uuid, balance - buyPrice);
            player.getInventory().addItem(new ItemStack(clicked.getType(), 1));
            player.sendMessage(Component.text("Da mua 1 " + clicked.getType().name() + " voi gia " + buyPrice + "$", NamedTextColor.GREEN));
        } else if (event.isRightClick()) {
            double sellPrice = prices[1];
            ItemStack target = new ItemStack(clicked.getType(), 1);
            if (!player.getInventory().containsAtLeast(target, 1)) {
                player.sendMessage(Component.text("Ban khong co vat pham nay trong tui de ban!", NamedTextColor.RED));
                return;
            }
            player.getInventory().removeItem(target);
            setBalance(uuid, balance + sellPrice);
            player.sendMessage(Component.text("Da ban 1 " + clicked.getType().name() + " nhan " + sellPrice + "$", NamedTextColor.GOLD));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Lenh nay chi danh cho nguoi choi.");
            return true;
        }

        if (command.getName().equalsIgnoreCase("shop")) {
            openShop(player);
            return true;
        }

        if (command.getName().equalsIgnoreCase("sell")) {
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand.getType() == Material.AIR || hand.getAmount() <= 0) {
                player.sendMessage(Component.text("Hay cam vat pham can ban tren tay phai!", NamedTextColor.RED));
                return true;
            }
            double[] prices = priceTable.get(hand.getType());
            if (prices == null) {
                player.sendMessage(Component.text("Vat pham nay chua co gia ban trong shop!", NamedTextColor.RED));
                return true;
            }
            int amount = hand.getAmount();
            double total = prices[1] * amount;
            player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
            setBalance(player.getUniqueId(), getBalance(player.getUniqueId()) + total);
            player.sendMessage(Component.text("Da ban " + amount + " " + hand.getType().name() + " duoc " + total + "$!", NamedTextColor.GOLD));
            return true;
        }

        return false;
    }
}
