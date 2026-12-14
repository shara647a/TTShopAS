package com.marz.customshop.listeners;

import com.marz.customshop.config.EconomyHook;
import com.marz.customshop.config.ShopConfigManager;
import com.marz.customshop.config.ShopConfigManager.SellEntry;
import com.marz.customshop.config.ShopConfigManager.ShopCategory;
import com.marz.customshop.config.ShopConfigManager.ShopItem;
import com.marz.customshop.gui.ShopGuiManager;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;

public class ShopListener implements Listener {

    private final JavaPlugin plugin;
    private final ShopConfigManager config;
    private final EconomyHook economy;
    private final ShopGuiManager gui;

    public ShopListener(JavaPlugin plugin, ShopConfigManager config, EconomyHook economy, ShopGuiManager gui) {
        this.plugin = plugin;
        this.config = config;
        this.economy = economy;
        this.gui = gui;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String title = PlainTextComponentSerializer.plainText().serialize(event.getView().title());

        if (title.equals(config.getMainTitle())) {
            event.setCancelled(true);
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;

            if (event.getRawSlot() == config.getTopSlot()) {
                gui.openTopGui(player);
                return;
            }
            if (event.getRawSlot() == config.getSellButtonSlot()) {
                gui.openSellGui(player);
                return;
            }
            for (ShopCategory cat : config.getCategories().values()) {
                if (cat.slot() == event.getRawSlot()) {
                    gui.openCategory(player, cat);
                    return;
                }
            }
            return;
        }

        if (title.equals(config.getTopTitle())) {
            event.setCancelled(true);
            if (event.getRawSlot() == 49) {
                gui.openMainShop(player);
            }
            return;
        }

        ShopCategory openCat = gui.getOpenCategory(player.getUniqueId());
        if (openCat != null && title.equals("Shop - " + openCat.name())) {
            event.setCancelled(true);
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;

            if (event.getRawSlot() == 49 && clicked.getType() == Material.BARRIER) {
                gui.clearPlayerState(player.getUniqueId());
                gui.openMainShop(player);
                return;
            }

            ShopItem item = openCat.items().stream()
                    .filter(it -> it.slot() == event.getRawSlot())
                    .findFirst()
                    .orElse(null);
            if (item == null) return;

            int qty = event.isShiftClick() ? 64 : 1;
            if (event.isLeftClick() && item.buyPrice() >= 0) {
                double cost = Math.round(item.buyPrice() * qty * 100.0) / 100.0;
                if (economy.withdraw(player, cost)) {
                    player.getInventory().addItem(new ItemStack(item.material(), qty));
                }
            } else if (event.isRightClick() && item.sellPrice() >= 0) {
                ItemStack check = new ItemStack(item.material(), qty);
                if (player.getInventory().containsAtLeast(check, qty)) {
                    SellEntry entry = config.getSellLookup().get(item.material());
                    String grp = entry != null ? entry.groupId() : "khoi";
                    double mult = config.getEffectiveMultiplier(player, grp);
                    double val = Math.round(item.sellPrice() * qty * mult * 100.0) / 100.0;
                    player.getInventory().removeItem(check);
                    economy.deposit(player, val);
                    config.recordGroupSales(player.getUniqueId(), Map.of(grp, qty));
                }
            }
            return;
        }

        if (title.equals(config.getSellTitle())) {
            Inventory top = event.getView().getTopInventory();
            boolean clickedTop = event.getClickedInventory() != null && event.getClickedInventory().equals(top);

            if (clickedTop && config.isSellControlSlot(event.getSlot())) {
                event.setCancelled(true);
                if (event.getSlot() == config.getConfirmSellSlot()) {
                    gui.executeGuiSale(player, top);
                }
                return;
            }

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline() && PlainTextComponentSerializer.plainText().serialize(player.getOpenInventory().title()).equals(config.getSellTitle())) {
                    gui.refreshSellGui(player, top);
                }
            });
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String title = PlainTextComponentSerializer.plainText().serialize(event.getView().title());
        if (!title.equals(config.getSellTitle())) return;

        for (int slot : event.getRawSlots()) {
            if (slot < 54 && config.isSellControlSlot(slot)) {
                event.setCancelled(true);
                return;
            }
        }

        Inventory top = event.getView().getTopInventory();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                gui.refreshSellGui(player, top);
            }
        });
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        gui.clearPlayerState(player.getUniqueId());

        String title = PlainTextComponentSerializer.plainText().serialize(event.getView().title());
        if (!title.equals(config.getSellTitle())) return;

        Inventory top = event.getInventory();
        for (int i = 0; i < top.getSize(); i++) {
            if (config.isSellControlSlot(i)) continue;
            ItemStack item = top.getItem(i);
            if (item != null && item.getType() != Material.AIR) {
                gui.returnItem(player, item);
            }
        }
    }
}
