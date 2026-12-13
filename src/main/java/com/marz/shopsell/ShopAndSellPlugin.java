package com.marz.shopsell;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class ShopAndSellPlugin extends JavaPlugin implements Listener {

    private record ShopItem(String id, int slot, Material material, double buyPrice, double sellPrice) {}
    private record ShopCategory(String id, int slot, Material icon, String name, List<String> lore, List<ShopItem> items) {}
    private record SellGroupDef(String id, int slot, Material icon, String name) {}
    private record SellEntry(double unitPrice, String groupId) {}

    private static final DecimalFormat MONEY_FMT = new DecimalFormat("#,##0.##");

    private Economy economy;

    private File shopFile;
    private FileConfiguration shopConfig;

    private String mainTitle;
    private String sellTitle;
    private int sellButtonSlot;
    private int confirmSellSlot;
    private int sellAllSlot;
    private String msgNoSellable;

    private double defaultMultiplier;
    private int itemsPerStep;
    private double upgradeStep;
    private double maxUpgrade;

    private final Map<String, Double> rankMultipliers = new LinkedHashMap<>();
    private final Map<String, SellGroupDef> sellGroups = new LinkedHashMap<>();
    private final Map<String, ShopCategory> categories = new LinkedHashMap<>();
    private final Map<Material, SellEntry> sellPriceLookup = new HashMap<>();

    private final Set<UUID> sellingPlayers = new HashSet<>();
    private final Map<UUID, ShopCategory> openCategoryMap = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        setupEconomy();
        loadShopConfig();
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("ShopAndSell da khoi dong thanh cong!");
    }

    @Override
    public void onDisable() {
        saveConfig();
    }

    private void setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) {
            getLogger().warning("Khong tim thay Vault! Dang dung so du du phong trong config.yml.");
            return;
        }
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            getLogger().warning("Vault da cai nhung chua co plugin kinh te dang ky Economy!");
            return;
        }
        this.economy = rsp.getProvider();
        getLogger().info("Da ket noi Vault Economy: " + economy.getName());
    }

    private double getBalance(Player player) {
        if (economy != null) {
            return economy.getBalance(player);
        }
        return getConfig().getDouble("fallback-balances." + player.getUniqueId(), 500.0);
    }

    private void depositBalance(Player player, double amount) {
        if (amount <= 0) return;
        if (economy != null) {
            economy.depositPlayer(player, amount);
            return;
        }
        UUID uuid = player.getUniqueId();
        double next = getConfig().getDouble("fallback-balances." + uuid, 500.0) + amount;
        getConfig().set("fallback-balances." + uuid, next);
        saveConfig();
    }

    private boolean withdrawBalance(Player player, double amount) {
        if (amount <= 0) return true;
        if (economy != null) {
            if (!economy.has(player, amount)) return false;
            return economy.withdrawPlayer(player, amount).transactionSuccess();
        }
        UUID uuid = player.getUniqueId();
        double bal = getConfig().getDouble("fallback-balances." + uuid, 500.0);
        if (bal < amount) return false;
        getConfig().set("fallback-balances." + uuid, bal - amount);
        saveConfig();
        return true;
    }

    private void loadShopConfig() {
        shopFile = new File(getDataFolder(), "shop.yml");
        if (!shopFile.exists()) {
            saveResource("shop.yml", false);
        }
        shopConfig = YamlConfiguration.loadConfiguration(shopFile);

        mainTitle = shopConfig.getString("settings.main-title", "Cửa Hàng (SHOP)");
        sellTitle = shopConfig.getString("settings.sell-title", "ĐẶT VẬT PHẨM VÀO ĐÂY ĐỂ BÁN");
        sellButtonSlot = clampSlot(shopConfig.getInt("settings.sell-button-slot", 49));
        confirmSellSlot = clampSlot(shopConfig.getInt("settings.confirm-sell-slot", 53));
        sellAllSlot = clampSlot(shopConfig.getInt("settings.sell-all-slot", 45));
        msgNoSellable = shopConfig.getString("settings.msg-no-sellable", "Không có đồ bán được.");

        defaultMultiplier = shopConfig.getDouble("multiplier.default", 1.0);
        itemsPerStep = Math.max(1, shopConfig.getInt("multiplier.items-per-step", 256));
        upgradeStep = Math.max(0.0, shopConfig.getDouble("multiplier.upgrade-step", 0.02));
        maxUpgrade = Math.max(0.0, shopConfig.getDouble("multiplier.max-upgrade", 0.50));

        rankMultipliers.clear();
        ConfigurationSection rankSec = shopConfig.getConfigurationSection("multiplier.ranks");
        if (rankSec != null) {
            for (String key : rankSec.getKeys(false)) {
                rankMultipliers.put(key.toLowerCase(Locale.ROOT), rankSec.getDouble(key, 1.0));
            }
        }

        sellGroups.clear();
        ConfigurationSection groupSec = shopConfig.getConfigurationSection("sell-groups");
        if (groupSec != null) {
            for (String gId : groupSec.getKeys(false)) {
                ConfigurationSection g = groupSec.getConfigurationSection(gId);
                if (g == null) continue;
                Material icon = Material.matchMaterial(g.getString("icon", "GRASS_BLOCK"));
                if (icon == null || icon == Material.AIR) icon = Material.GRASS_BLOCK;
                sellGroups.put(gId, new SellGroupDef(
                        gId,
                        clampSlot(g.getInt("slot", 46)),
                        icon,
                        g.getString("name", gId)
                ));
            }
        }

        categories.clear();
        sellPriceLookup.clear();

        ConfigurationSection sellSec = shopConfig.getConfigurationSection("sell-prices");
        if (sellSec != null) {
            for (String matKey : sellSec.getKeys(false)) {
                Material mat = Material.matchMaterial(matKey.toUpperCase(Locale.ROOT));
                if (mat == null || mat == Material.AIR) continue;

                String rawVal = sellSec.getString(matKey, "");
                String[] parts = rawVal.split("\\|");
                try {
                    double price = Double.parseDouble(parts[0].trim());
                    String groupId = parts.length > 1 ? parts[1].trim().toLowerCase(Locale.ROOT) : "khoi";
                    if (price >= 0) {
                        sellPriceLookup.put(mat, new SellEntry(price, groupId));
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }

        ConfigurationSection catSection = shopConfig.getConfigurationSection("categories");
        if (catSection == null) return;

        for (String catId : catSection.getKeys(false)) {
            ConfigurationSection sec = catSection.getConfigurationSection(catId);
            if (sec == null) continue;

            int slot = clampSlot(sec.getInt("slot", 10));
            Material icon = Material.matchMaterial(sec.getString("icon", "CHEST"));
            if (icon == null || icon == Material.AIR) icon = Material.CHEST;
            String name = sec.getString("name", catId);
            List<String> lore = sec.getStringList("lore");

            List<ShopItem> items = new ArrayList<>();
            ConfigurationSection itemSection = sec.getConfigurationSection("items");
            if (itemSection != null) {
                for (String itemId : itemSection.getKeys(false)) {
                    ConfigurationSection iSec = itemSection.getConfigurationSection(itemId);
                    if (iSec == null) continue;

                    int iSlot = clampSlot(iSec.getInt("slot", 10));
                    Material mat = Material.matchMaterial(iSec.getString("material", "STONE"));
                    if (mat == null || mat == Material.AIR) continue;

                    double buy = iSec.getDouble("buy", -1.0);
                    double sell = iSec.getDouble("sell", -1.0);
                    if (buy > 0 && sell >= buy * 0.5) {
                        sell = Math.round((buy * 0.45) * 100.0) / 100.0;
                    }

                    items.add(new ShopItem(itemId, iSlot, mat, buy, sell));
                    if (sell >= 0 && !sellPriceLookup.containsKey(mat)) {
                        sellPriceLookup.put(mat, new SellEntry(sell, "khoi"));
                    }
                }
            }

            categories.put(catId, new ShopCategory(catId, slot, icon, name, lore, items));
        }
    }

    private int clampSlot(int slot) {
        return Math.max(0, Math.min(53, slot));
    }

    private String fmt(double val) {
        return MONEY_FMT.format(val);
    }

    private double getRankBaseMultiplier(Player player) {
        double base = defaultMultiplier;
        for (Map.Entry<String, Double> entry : rankMultipliers.entrySet()) {
            if (player.hasPermission("shopandsell.multiplier." + entry.getKey())) {
                base = Math.max(base, entry.getValue());
            }
        }
        return base;
    }

    private int getGroupSoldCount(UUID uuid, String groupId) {
        return getConfig().getInt("group-sold." + uuid + "." + groupId, 0);
    }

    private double getGroupUpgradeBonus(UUID uuid, String groupId) {
        int sold = getGroupSoldCount(uuid, groupId);
        int steps = sold / itemsPerStep;
        return Math.min(maxUpgrade, Math.round(steps * upgradeStep * 100.0) / 100.0);
    }

    private double getGroupMultiplier(Player player, String groupId) {
        double total = getRankBaseMultiplier(player) + getGroupUpgradeBonus(player.getUniqueId(), groupId);
        return Math.round(total * 100.0) / 100.0;
    }

    private void recordGroupSales(UUID uuid, Map<String, Integer> soldByGroup) {
        if (soldByGroup.isEmpty()) return;
        for (Map.Entry<String, Integer> entry : soldByGroup.entrySet()) {
            String path = "group-sold." + uuid + "." + entry.getKey();
            int current = getConfig().getInt(path, 0);
            getConfig().set(path, current + entry.getValue());
        }
        saveConfig();
    }

    private boolean isControlSlot(int slot) {
        if (slot == confirmSellSlot || slot == sellAllSlot) return true;
        for (SellGroupDef g : sellGroups.values()) {
            if (g.slot() == slot) return true;
        }
        return false;
    }

    private void openMainShop(Player player) {
        Inventory inv = Bukkit.createInventory(player, 54, Component.text(mainTitle, NamedTextColor.DARK_GREEN));

        for (ShopCategory cat : categories.values()) {
            ItemStack icon = new ItemStack(cat.icon(), 1);
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                meta.displayName(Component.text(cat.name(), NamedTextColor.GOLD));
                List<Component> loreLines = new ArrayList<>();
                for (String line : cat.lore()) {
                    loreLines.add(Component.text(line, NamedTextColor.GRAY));
                }
                meta.lore(loreLines);
                icon.setItemMeta(meta);
            }
            inv.setItem(cat.slot(), icon);
        }

        double rankMult = getRankBaseMultiplier(player);
        ItemStack sellBtn = new ItemStack(Material.EMERALD_BLOCK, 1);
        ItemMeta sellMeta = sellBtn.getItemMeta();
        if (sellMeta != null) {
            sellMeta.displayName(Component.text("MỞ MENU BÁN (/SELL)", NamedTextColor.GREEN));
            sellMeta.lore(List.of(
                    Component.text("HỆ SỐ RANK CƠ BẢN: x" + rankMult, NamedTextColor.AQUA),
                    Component.text("Số dư: $" + fmt(getBalance(player)), NamedTextColor.YELLOW),
                    Component.text("- NHẤP ĐỂ MỞ RƯƠNG BÁN 54 Ô", NamedTextColor.GRAY)
            ));
            sellBtn.setItemMeta(sellMeta);
        }
        inv.setItem(sellButtonSlot, sellBtn);

        player.openInventory(inv);
    }

    private void openCategoryShop(Player player, ShopCategory category) {
        openCategoryMap.put(player.getUniqueId(), category);
        Inventory inv = Bukkit.createInventory(player, 54, Component.text("Shop - " + category.name(), NamedTextColor.GOLD));

        for (ShopItem shopItem : category.items()) {
            ItemStack stack = new ItemStack(shopItem.material(), 1);
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                List<Component> lore = new ArrayList<>();
                if (shopItem.buyPrice() >= 0) {
                    lore.add(Component.text("Chuột trái: Mua 1 ($" + fmt(shopItem.buyPrice()) + ")", NamedTextColor.GREEN));
                } else {
                    lore.add(Component.text("Chuột trái: Không bán", NamedTextColor.RED));
                }
                if (shopItem.sellPrice() >= 0) {
                    SellEntry entry = sellPriceLookup.get(shopItem.material());
                    String grp = entry != null ? entry.groupId() : "khoi";
                    double mult = getGroupMultiplier(player, grp);
                    double finalSell = Math.round(shopItem.sellPrice() * mult * 100.0) / 100.0;
                    lore.add(Component.text("Chuột phải: Bán 1 ($" + fmt(finalSell) + " | x" + mult + ")", NamedTextColor.GOLD));
                } else {
                    lore.add(Component.text("Chuột phải: Không thu mua", NamedTextColor.RED));
                }
                meta.lore(lore);
                stack.setItemMeta(meta);
            }
            inv.setItem(shopItem.slot(), stack);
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

    private void openSellGui(Player player) {
        Inventory inv = Bukkit.createInventory(player, 54, Component.text(sellTitle, NamedTextColor.DARK_AQUA));
        sellingPlayers.add(player.getUniqueId());
        refreshSellGui(player, inv);
        player.openInventory(inv);
    }

    private void refreshSellGui(Player player, Inventory inv) {
        UUID uuid = player.getUniqueId();

        for (SellGroupDef g : sellGroups.values()) {
            double gMult = getGroupMultiplier(player, g.id());
            int soldCount = getGroupSoldCount(uuid, g.id());
            int remainder = soldCount % itemsPerStep;
            int toNext = itemsPerStep - remainder;

            ItemStack icon = new ItemStack(g.icon(), 1);
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                meta.displayName(Component.text(g.name(), NamedTextColor.GOLD));
                meta.lore(List.of(
                        Component.text("Hệ số nhóm hiện tại: x" + gMult, NamedTextColor.AQUA),
                        Component.text("Đã bán tích lũy: " + soldCount + " vật phẩm", NamedTextColor.YELLOW),
                        Component.text("Còn " + toNext + " món nữa để +" + upgradeStep + "x", NamedTextColor.GRAY)
                ));
                icon.setItemMeta(meta);
            }
            inv.setItem(g.slot(), icon);
        }

        int totalQty = 0;
        double totalValue = 0.0;
        Map<String, Integer> qtyByGroup = new LinkedHashMap<>();
        Map<String, Double> valByGroup = new LinkedHashMap<>();

        for (int i = 0; i < inv.getSize(); i++) {
            if (isControlSlot(i)) continue;
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType() == Material.AIR) continue;

            SellEntry entry = sellPriceLookup.get(item.getType());
            if (entry != null && entry.unitPrice() > 0) {
                int amt = item.getAmount();
                double gMult = getGroupMultiplier(player, entry.groupId());
                double stackVal = entry.unitPrice() * amt * gMult;

                totalQty += amt;
                totalValue += stackVal;
                qtyByGroup.merge(entry.groupId(), amt, Integer::sum);
                valByGroup.merge(entry.groupId(), stackVal, Double::sum);
            }
        }

        double roundedTotal = Math.round(totalValue * 100.0) / 100.0;

        ItemStack sellAllBtn = new ItemStack(Material.GOLD_INGOT, 1);
        ItemMeta sellAllMeta = sellAllBtn.getItemMeta();
        if (sellAllMeta != null) {
            sellAllMeta.displayName(Component.text("BÁN TẤT CẢ TÚI ĐỒ", NamedTextColor.GOLD));
            sellAllMeta.lore(List.of(
                    Component.text("Tự phân loại & nhân hệ số từng nhóm", NamedTextColor.AQUA),
                    Component.text("Nhấp để bán sạch đồ có giá trong túi", NamedTextColor.GRAY)
            ));
            sellAllBtn.setItemMeta(sellAllMeta);
        }
        inv.setItem(sellAllSlot, sellAllBtn);

        ItemStack confirm = new ItemStack(Material.LIME_STAINED_GLASS_PANE, 1);
        ItemMeta meta = confirm.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("SELL ($" + fmt(roundedTotal) + ")", NamedTextColor.GREEN));

            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("TỔNG SỐ LƯỢNG: " + totalQty + " vật phẩm", NamedTextColor.AQUA));
            lore.add(Component.text("TỔNG NHẬN ĐƯỢC: $" + fmt(roundedTotal), NamedTextColor.YELLOW));

            if (!qtyByGroup.isEmpty()) {
                lore.add(Component.text("--- Chi tiết phân loại ---", NamedTextColor.DARK_GRAY));
                for (Map.Entry<String, Integer> e : qtyByGroup.entrySet()) {
                    String gId = e.getKey();
                    SellGroupDef gDef = sellGroups.get(gId);
                    String gLabel = gDef != null ? gDef.name() : gId.toUpperCase(Locale.ROOT);
                    double gMult = getGroupMultiplier(player, gId);
                    double gMoney = Math.round(valByGroup.getOrDefault(gId, 0.0) * 100.0) / 100.0;
                    lore.add(Component.text(gLabel + ": " + e.getValue() + " món (x" + gMult + ") -> $" + fmt(gMoney), NamedTextColor.GREEN));
                }
            } else {
                lore.add(Component.text("Đặt vật phẩm vào ô trống để tính giá", NamedTextColor.GRAY));
            }

            meta.lore(lore);
            confirm.setItemMeta(meta);
        }
        inv.setItem(confirmSellSlot, confirm);
    }

    private void sellFromGui(Player player, Inventory inv, boolean closeAfter) {
        double totalEarned = 0.0;
        int totalSoldItems = 0;
        Map<String, Integer> soldByGroup = new HashMap<>();

        for (int i = 0; i < inv.getSize(); i++) {
            if (isControlSlot(i)) continue;
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType() == Material.AIR) continue;

            SellEntry entry = sellPriceLookup.get(item.getType());
            if (entry != null && entry.unitPrice() > 0) {
                int amt = item.getAmount();
                double gMult = getGroupMultiplier(player, entry.groupId());
                totalEarned += entry.unitPrice() * amt * gMult;
                totalSoldItems += amt;
                soldByGroup.merge(entry.groupId(), amt, Integer::sum);
                inv.setItem(i, null);
            } else {
                returnItemToPlayer(player, item);
                inv.setItem(i, null);
            }
        }

        finishSale(player, totalEarned, totalSoldItems, soldByGroup, closeAfter);
    }

    private void sellAllInventory(Player player, boolean closeAfter) {
        double totalEarned = 0.0;
        int totalSoldItems = 0;
        Map<String, Integer> soldByGroup = new HashMap<>();

        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType() == Material.AIR) continue;

            SellEntry entry = sellPriceLookup.get(item.getType());
            if (entry != null && entry.unitPrice() > 0) {
                int amt = item.getAmount();
                double gMult = getGroupMultiplier(player, entry.groupId());
                totalEarned += entry.unitPrice() * amt * gMult;
                totalSoldItems += amt;
                soldByGroup.merge(entry.groupId(), amt, Integer::sum);
                contents[i] = null;
            }
        }
        player.getInventory().setStorageContents(contents);

        finishSale(player, totalEarned, totalSoldItems, soldByGroup, closeAfter);
    }

    private void finishSale(Player player, double rawEarned, int totalSoldItems, Map<String, Integer> soldByGroup, boolean closeAfter) {
        if (totalSoldItems <= 0) {
            player.sendMessage(Component.text(msgNoSellable, NamedTextColor.RED));
            if (closeAfter) {
                sellingPlayers.remove(player.getUniqueId());
                player.closeInventory();
            }
            return;
        }

        double earned = Math.round(rawEarned * 100.0) / 100.0;
        depositBalance(player, earned);
        recordGroupSales(player.getUniqueId(), soldByGroup);

        player.sendMessage(Component.text(
                "Đã bán " + totalSoldItems + " vật phẩm, nhận $" + fmt(earned) + "!",
                NamedTextColor.GOLD
        ));

        if (closeAfter) {
            sellingPlayers.remove(player.getUniqueId());
            player.closeInventory();
        }
    }

    private void returnItemToPlayer(Player player, ItemStack item) {
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(item.clone());
        for (ItemStack drop : leftover.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), drop);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        String viewTitle = PlainTextComponentSerializer.plainText().serialize(event.getView().title());

        if (viewTitle.equals(mainTitle)) {
            event.setCancelled(true);
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;

            if (event.getRawSlot() == sellButtonSlot) {
                openSellGui(player);
                return;
            }

            for (ShopCategory cat : categories.values()) {
                if (cat.slot() == event.getRawSlot()) {
                    openCategoryShop(player, cat);
                    return;
                }
            }
            return;
        }

        ShopCategory matchedCat = openCategoryMap.get(player.getUniqueId());
        if (matchedCat != null && viewTitle.equals("Shop - " + matchedCat.name())) {
            event.setCancelled(true);
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;

            if (event.getRawSlot() == 49 && clicked.getType() == Material.BARRIER) {
                openCategoryMap.remove(player.getUniqueId());
                openMainShop(player);
                return;
            }

            ShopItem matchedItem = matchedCat.items().stream()
                    .filter(it -> it.slot() == event.getRawSlot())
                    .findFirst()
                    .orElse(null);
            if (matchedItem == null) return;

            if (event.isLeftClick()) {
                if (matchedItem.buyPrice() < 0) {
                    player.sendMessage(Component.text("Vật phẩm này không hỗ trợ mua!", NamedTextColor.RED));
                    return;
                }
                if (!withdrawBalance(player, matchedItem.buyPrice())) {
                    player.sendMessage(Component.text("Không đủ tiền! Số dư: $" + fmt(getBalance(player)), NamedTextColor.RED));
                    return;
                }
                player.getInventory().addItem(new ItemStack(matchedItem.material(), 1));
                player.sendMessage(Component.text("Đã mua 1 " + matchedItem.material().name() + " (-$" + fmt(matchedItem.buyPrice()) + ")", NamedTextColor.GREEN));
            } else if (event.isRightClick()) {
                if (matchedItem.sellPrice() < 0) {
                    player.sendMessage(Component.text("Vật phẩm này không hỗ trợ bán!", NamedTextColor.RED));
                    return;
                }
                ItemStack target = new ItemStack(matchedItem.material(), 1);
                if (!player.getInventory().containsAtLeast(target, 1)) {
                    player.sendMessage(Component.text("Bạn không có vật phẩm này trong túi để bán!", NamedTextColor.RED));
                    return;
                }
                SellEntry entry = sellPriceLookup.get(matchedItem.material());
                String grp = entry != null ? entry.groupId() : "khoi";
                double mult = getGroupMultiplier(player, grp);
                double finalSell = Math.round(matchedItem.sellPrice() * mult * 100.0) / 100.0;

                player.getInventory().removeItem(target);
                depositBalance(player, finalSell);
                recordGroupSales(player.getUniqueId(), Map.of(grp, 1));
                player.sendMessage(Component.text("Đã bán 1 " + matchedItem.material().name() + " (+$" + fmt(finalSell) + " | x" + mult + ")", NamedTextColor.GOLD));
            }
            return;
        }

        if (viewTitle.equals(sellTitle)) {
            Inventory top = event.getView().getTopInventory();
            boolean clickedTop = event.getClickedInventory() != null && event.getClickedInventory().equals(top);

            if (clickedTop && isControlSlot(event.getSlot())) {
                event.setCancelled(true);
                if (event.getSlot() == confirmSellSlot) {
                    sellFromGui(player, top, true);
                } else if (event.getSlot() == sellAllSlot) {
                    sellAllInventory(player, true);
                }
                return;
            }

            Bukkit.getScheduler().runTask(this, () -> {
                if (player.isOnline() && sellingPlayers.contains(player.getUniqueId())) {
                    refreshSellGui(player, top);
                }
            });
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String viewTitle = PlainTextComponentSerializer.plainText().serialize(event.getView().title());
        if (!viewTitle.equals(sellTitle)) return;

        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot < 54 && isControlSlot(rawSlot)) {
                event.setCancelled(true);
                return;
            }
        }

        Inventory top = event.getView().getTopInventory();
        Bukkit.getScheduler().runTask(this, () -> {
            if (player.isOnline() && sellingPlayers.contains(player.getUniqueId())) {
                refreshSellGui(player, top);
            }
        });
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;

        String closedTitle = PlainTextComponentSerializer.plainText().serialize(event.getView().title());
        ShopCategory closedCategory = openCategoryMap.get(player.getUniqueId());
        if (closedCategory != null && closedTitle.equals("Shop - " + closedCategory.name())) {
            openCategoryMap.remove(player.getUniqueId());
        }

        if (!sellingPlayers.remove(player.getUniqueId())) return;

        Inventory top = event.getInventory();
        for (int i = 0; i < top.getSize(); i++) {
            if (isControlSlot(i)) continue;
            ItemStack item = top.getItem(i);
            if (item != null && item.getType() != Material.AIR) {
                returnItemToPlayer(player, item);
            }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("shop")) {
            if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
                if (!sender.isOp()) {
                    sender.sendMessage("Bạn không có quyền dùng lệnh này.");
                    return true;
                }
                loadShopConfig();
                sender.sendMessage("Đã tải lại cấu hình shop.yml!");
                return true;
            }
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Lệnh này chỉ dành cho người chơi.");
                return true;
            }
            openMainShop(player);
            return true;
        }

        if (command.getName().equalsIgnoreCase("sell")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Lệnh này chỉ dành cho người chơi.");
                return true;
            }
            if (args.length > 0 && args[0].equalsIgnoreCase("all")) {
                sellAllInventory(player, false);
                return true;
            }
            openSellGui(player);
            return true;
        }

        return false;
    }
}
