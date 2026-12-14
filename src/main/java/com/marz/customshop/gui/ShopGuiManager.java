package com.marz.customshop.gui;

import com.marz.customshop.config.EconomyHook;
import com.marz.customshop.config.ShopConfigManager;
import com.marz.customshop.config.ShopConfigManager.SellEntry;
import com.marz.customshop.config.ShopConfigManager.SellGroup;
import com.marz.customshop.config.ShopConfigManager.ShopCategory;
import com.marz.customshop.config.ShopConfigManager.ShopItem;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class ShopGuiManager {

    public enum MenuType {
        MAIN,
        TOP,
        CATEGORY,
        SELL
    }

    public static class ShopHolder implements InventoryHolder {
        private final MenuType type;
        private final ShopCategory category;
        private Inventory inventory;

        public ShopHolder(MenuType type, ShopCategory category) {
            this.type = type;
            this.category = category;
        }

        public MenuType getType() {
            return type;
        }

        public ShopCategory getCategory() {
            return category;
        }

        public void setInventory(Inventory inventory) {
            this.inventory = inventory;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private static final DecimalFormat PRICE_FMT = new DecimalFormat("0.##");
    private static final DecimalFormat BAL_FMT = new DecimalFormat("#,##0.##");

    private final ShopConfigManager config;
    private final EconomyHook economy;

    public ShopGuiManager(ShopConfigManager config, EconomyHook economy) {
        this.config = config;
        this.economy = economy;
    }

    public void openMainShop(Player player) {
        ShopHolder holder = new ShopHolder(MenuType.MAIN, null);
        Inventory inv = Bukkit.createInventory(holder, 54, Component.text(config.getMainTitle(), NamedTextColor.DARK_GREEN));
        holder.setInventory(inv);

        for (ShopCategory cat : config.getCategories().values()) {
            ItemStack item = new ItemStack(cat.icon(), 1);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.displayName(Component.text(cat.name(), NamedTextColor.GOLD));
                List<Component> lore = new ArrayList<>();
                for (String s : cat.lore()) {
                    lore.add(Component.text(s, NamedTextColor.GRAY));
                }
                meta.lore(lore);
                item.setItemMeta(meta);
            }
            inv.setItem(cat.slot(), item);
        }

        double bal = economy.getBalance(player);
        ItemStack topBtn = new ItemStack(Material.GOLD_INGOT, 1);
        ItemMeta topMeta = topBtn.getItemMeta();
        if (topMeta != null) {
            topMeta.displayName(Component.text("TOP PHÚ HỘ (TOP 10)", NamedTextColor.GOLD));
            topMeta.lore(List.of(
                    Component.text("SỐ DƯ CỦA BẠN: $" + BAL_FMT.format(bal), NamedTextColor.YELLOW),
                    Component.text("HẠNG HIỆN TẠI: #1", NamedTextColor.AQUA),
                    Component.text("- NHẤP ĐỂ XEM 10 NGƯỜI GIÀU NHẤT", NamedTextColor.GRAY)
            ));
            topBtn.setItemMeta(topMeta);
        }
        inv.setItem(config.getTopSlot(), topBtn);

        ItemStack sellBtn = new ItemStack(Material.EMERALD_BLOCK, 1);
        ItemMeta sellMeta = sellBtn.getItemMeta();
        if (sellMeta != null) {
            sellMeta.displayName(Component.text("ĐẶT VẬT PHẨM VÀO ĐÂY ĐỂ BÁN", NamedTextColor.GREEN));
            sellMeta.lore(List.of(
                    Component.text("Số dư: $" + BAL_FMT.format(bal), NamedTextColor.YELLOW),
                    Component.text("- NHẤP ĐỂ MỞ MENU BÁN", NamedTextColor.GRAY)
            ));
            sellBtn.setItemMeta(sellMeta);
        }
        inv.setItem(config.getSellButtonSlot(), sellBtn);

        player.openInventory(inv);
    }

    public void openTopGui(Player player) {
        ShopHolder holder = new ShopHolder(MenuType.TOP, null);
        Inventory inv = Bukkit.createInventory(holder, 54, Component.text(config.getTopTitle(), NamedTextColor.GOLD));
        holder.setInventory(inv);

        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        players.sort(Comparator.comparingDouble(economy::getBalance).reversed());

        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21};
        for (int i = 0; i < slots.length; i++) {
            ItemStack item = new ItemStack(i == 0 ? Material.DIAMOND_BLOCK : Material.GOLD_BLOCK, 1);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                if (i < players.size()) {
                    Player p = players.get(i);
                    meta.displayName(Component.text("HẠNG #" + (i + 1) + " - " + p.getName(), NamedTextColor.YELLOW));
                    meta.lore(List.of(Component.text("Số dư: $" + BAL_FMT.format(economy.getBalance(p)), NamedTextColor.GREEN)));
                } else {
                    meta.displayName(Component.text("HẠNG #" + (i + 1) + " - TRỐNG", NamedTextColor.GRAY));
                    meta.lore(List.of(Component.text("CHƯA CÓ DỮ LIỆU NGƯỜI CHƠI", NamedTextColor.DARK_GRAY)));
                }
                item.setItemMeta(meta);
            }
            inv.setItem(slots[i], item);
        }

        ItemStack back = new ItemStack(Material.BARRIER, 1);
        ItemMeta backMeta = back.getItemMeta();
        if (backMeta != null) {
            backMeta.displayName(Component.text("Quay lại Shop chính", NamedTextColor.RED));
            back.setItemMeta(backMeta);
        }
        inv.setItem(49, back);

        player.openInventory(inv);
    }

    public void openCategory(Player player, ShopCategory category) {
        ShopHolder holder = new ShopHolder(MenuType.CATEGORY, category);
        Inventory inv = Bukkit.createInventory(holder, 54, Component.text("Shop - " + category.name(), NamedTextColor.GOLD));
        holder.setInventory(inv);

        for (ShopItem si : category.items()) {
            ItemStack stack = new ItemStack(si.material(), 1);
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                List<Component> lore = new ArrayList<>();
                if (si.buyPrice() >= 0) {
                    lore.add(Component.text("Giá mua: $" + PRICE_FMT.format(si.buyPrice()), NamedTextColor.GREEN));
                }
                if (si.sellPrice() >= 0) {
                    SellEntry entry = config.getSellLookup().get(si.material());
                    String grp = entry != null ? entry.groupId() : "khoi";
                    double mult = config.getEffectiveMultiplier(player, grp);
                    double sellVal = Math.round(si.sellPrice() * mult * 100.0) / 100.0;
                    lore.add(Component.text("Giá bán: $" + PRICE_FMT.format(sellVal) + " (x" + mult + ")", NamedTextColor.GOLD));
                }
                lore.add(Component.text("Nhấp để chọn số lượng", NamedTextColor.GRAY));
                meta.lore(lore);
                stack.setItemMeta(meta);
            }
            inv.setItem(si.slot(), stack);
        }

        ItemStack back = new ItemStack(Material.BARRIER, 1);
        ItemMeta backMeta = back.getItemMeta();
        if (backMeta != null) {
            backMeta.displayName(Component.text("Quay lại Shop chính", NamedTextColor.RED));
            back.setItemMeta(backMeta);
        }
        inv.setItem(49, back);

        player.openInventory(inv);
    }

    public void openSellGui(Player player) {
        ShopHolder holder = new ShopHolder(MenuType.SELL, null);
        Inventory inv = Bukkit.createInventory(holder, 54, Component.text(config.getSellTitle(), NamedTextColor.DARK_AQUA));
        holder.setInventory(inv);
        refreshSellGui(player, inv);
        player.openInventory(inv);
    }

    public void refreshSellGui(Player player, Inventory inv) {
        UUID uuid = player.getUniqueId();
        int step = config.getItemsPerStep();

        for (SellGroup g : config.getSellGroups().values()) {
            double currentMult = config.getEffectiveMultiplier(player, g.id());
            double nextMult = Math.round((currentMult + config.getUpgradeStep()) * 100.0) / 100.0;
            int sold = config.getGroupSold(uuid, g.id());
            int inStep = sold % step;
            double pct = Math.max(0.0, Math.min(100.0, (inStep * 100.0) / step));
            int filled = (int) Math.round((pct / 100.0) * 16.0);
            String bar = "|".repeat(filled) + ".".repeat(16 - filled) + " " + String.format(Locale.US, "%.1f%%", pct);

            ItemStack icon = new ItemStack(g.icon(), 1);
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                meta.displayName(Component.text(g.name(), NamedTextColor.GOLD));
                meta.lore(List.of(
                        Component.text("HỆ SỐ TIẾP THEO: x" + nextMult, NamedTextColor.AQUA),
                        Component.text(bar, NamedTextColor.YELLOW),
                        Component.text("Bán " + g.name().toLowerCase(Locale.ROOT) + " để nâng cấp hệ số bán của bạn", NamedTextColor.GRAY),
                        Component.text("- NHẤP ĐỂ XEM TIẾN TRÌNH", NamedTextColor.DARK_GRAY)
                ));
                icon.setItemMeta(meta);
            }
            inv.setItem(g.slot(), icon);
        }

        int totalQty = 0;
        double totalMoney = 0.0;
        double activeMult = config.getRankMultiplier(player);
        Map<String, Integer> qtyByGroup = new LinkedHashMap<>();

        for (int i = 0; i < inv.getSize(); i++) {
            if (config.isSellControlSlot(i)) continue;
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType() == Material.AIR) continue;

            SellEntry entry = config.getSellLookup().get(item.getType());
            if (entry != null && entry.unitPrice() > 0) {
                int amt = item.getAmount();
                double gMult = config.getEffectiveMultiplier(player, entry.groupId());
                activeMult = Math.max(activeMult, gMult);
                totalQty += amt;
                totalMoney += entry.unitPrice() * amt * gMult;
                qtyByGroup.merge(entry.groupId(), amt, Integer::sum);
            }
        }

        double rounded = Math.round(totalMoney * 100.0) / 100.0;
        ItemStack confirm = new ItemStack(Material.LIME_STAINED_GLASS_PANE, 1);
        ItemMeta meta = confirm.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("SELL ($" + PRICE_FMT.format(rounded) + ")", NamedTextColor.GREEN));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("SỐ LƯỢNG: " + totalQty + " | HỆ SỐ: x" + activeMult, NamedTextColor.AQUA));
            lore.add(Component.text("NHẬN ĐƯỢC: $" + PRICE_FMT.format(rounded), NamedTextColor.YELLOW));
            if (!qtyByGroup.isEmpty()) {
                for (Map.Entry<String, Integer> e : qtyByGroup.entrySet()) {
                    SellGroup gDef = config.getSellGroups().get(e.getKey());
                    String label = gDef != null ? gDef.name() : e.getKey().toUpperCase(Locale.ROOT);
                    lore.add(Component.text(label + ": " + e.getValue() + " món", NamedTextColor.GREEN));
                }
            } else {
                lore.add(Component.text("Đặt đồ vào ô trống để bán", NamedTextColor.GRAY));
            }
            meta.lore(lore);
            confirm.setItemMeta(meta);
        }
        inv.setItem(config.getConfirmSellSlot(), confirm);
    }

    public void executeGuiSale(Player player, Inventory inv) {
        double earnedRaw = 0.0;
        int soldTotal = 0;
        Map<String, Integer> soldByGroup = new HashMap<>();

        for (int i = 0; i < inv.getSize(); i++) {
            if (config.isSellControlSlot(i)) continue;
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType() == Material.AIR) continue;

            SellEntry entry = config.getSellLookup().get(item.getType());
            if (entry != null && entry.unitPrice() > 0) {
                int amt = item.getAmount();
                earnedRaw += entry.unitPrice() * amt * config.getEffectiveMultiplier(player, entry.groupId());
                soldTotal += amt;
                soldByGroup.merge(entry.groupId(), amt, Integer::sum);
                inv.setItem(i, null);
            } else {
                returnItem(player, item);
                inv.setItem(i, null);
            }
        }

        completeSale(player, earnedRaw, soldTotal, soldByGroup, true);
    }

    public void executeSellAll(Player player, boolean closeAfter) {
        double earnedRaw = 0.0;
        int soldTotal = 0;
        Map<String, Integer> soldByGroup = new HashMap<>();

        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType() == Material.AIR) continue;

            SellEntry entry = config.getSellLookup().get(item.getType());
            if (entry != null && entry.unitPrice() > 0) {
                int amt = item.getAmount();
                earnedRaw += entry.unitPrice() * amt * config.getEffectiveMultiplier(player, entry.groupId());
                soldTotal += amt;
                soldByGroup.merge(entry.groupId(), amt, Integer::sum);
                contents[i] = null;
            }
        }
        player.getInventory().setStorageContents(contents);

        completeSale(player, earnedRaw, soldTotal, soldByGroup, closeAfter);
    }

    private void completeSale(Player player, double earnedRaw, int soldTotal, Map<String, Integer> soldByGroup, boolean closeAfter) {
        if (soldTotal <= 0) {
            player.sendMessage(Component.text(config.getMsgNoSellable(), NamedTextColor.RED));
            if (closeAfter) {
                player.closeInventory();
            }
            return;
        }
        double earned = Math.round(earnedRaw * 100.0) / 100.0;
        economy.deposit(player, earned);
        config.recordGroupSales(player.getUniqueId(), soldByGroup);
        player.sendMessage(Component.text("Đã bán " + soldTotal + " vật phẩm, nhận $" + PRICE_FMT.format(earned) + "!", NamedTextColor.GOLD));
        if (closeAfter) {
            player.closeInventory();
        }
    }

    public void returnItem(Player player, ItemStack item) {
        Map<Integer, ItemStack> left = player.getInventory().addItem(item.clone());
        for (ItemStack drop : left.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), drop);
        }
    }
}
