package com.marz.shopsell;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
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
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Comparator;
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

    private static final DecimalFormat MONEY_FMT = new DecimalFormat("0.##");
    private static final DecimalFormat BAL_FMT = new DecimalFormat("#,##0.##");

    private Economy economy;
    private NamespacedKey priceLoreKey;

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
        this.priceLoreKey = new NamespacedKey(this, "live_price_lines");
        saveDefaultConfig();
        setupEconomy();
        loadShopConfig();
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("ShopAndSell da bat thanh cong!");
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            cleanPlayerInventoryLore(p);
        }
        saveConfig();
    }

    private void setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) {
            getLogger().warning("Khong tim thay Vault! Dang dung so du noi bo.");
            return;
        }
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            getLogger().warning("Chua co plugin kinh te dang ky Economy voi Vault!");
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
        upgradeStep = Math.max(0.0, shopConfig.getDouble("multiplier.upgrade-step", 0.05));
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

    private String fmtPrice(double val) {
        return MONEY_FMT.format(val);
    }

    private String fmtBalance(double val) {
        return BAL_FMT.format(val);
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

    private ItemStack applyPriceLore(Player player, ItemStack item) {
        if (item == null || item.getType() == Material.AIR) return item;
        ItemStack clean = stripPriceLore(item.clone());
        SellEntry entry = sellPriceLookup.get(clean.getType());
        if (entry == null || entry.unitPrice() <= 0) return clean;

        double mult = getGroupMultiplier(player, entry.groupId());
        double total = Math.round(entry.unitPrice() * clean.getAmount() * mult * 100.0) / 100.0;

        ItemMeta meta = clean.getItemMeta();
        if (meta == null) return clean;
        List<Component> lore = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lore.add(Component.text("giá: $" + fmtPrice(total) + " x" + mult, NamedTextColor.GRAY));
        meta.lore(lore);
        meta.getPersistentDataContainer().set(priceLoreKey, PersistentDataType.INTEGER, 1);
        clean.setItemMeta(meta);
        return clean;
    }

    private ItemStack stripPriceLore(ItemStack item) {
        if (item == null || item.getType() == Material.AIR) return item;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;

        Integer lines = meta.getPersistentDataContainer().get(priceLoreKey, PersistentDataType.INTEGER);
        if (lines != null && lines > 0 && meta.lore() != null && meta.lore().size() >= lines) {
            List<Component> base = new ArrayList<>(meta.lore().subList(0, meta.lore().size() - lines));
            meta.lore(base.isEmpty() ? null : base);
            meta.getPersistentDataContainer().remove(priceLoreKey);
            item.setItemMeta(meta);
        }
        return item;
    }

    private void refreshPlayerInventoryPrices(Player player) {
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            contents[i] = applyPriceLore(player, contents[i]);
        }
        player.getInventory().setContents(contents);
    }

    private void cleanPlayerInventoryLore(Player player) {
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            contents[i] = stripPriceLore(contents[i]);
        }
        player.getInventory().setContents(contents);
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

        double bal = getBalance(player);
        ItemStack topBtn = new ItemStack(Material.GOLD_INGOT, 1);
        ItemMeta topMeta = topBtn.getItemMeta();
        if (topMeta != null) {
            topMeta.displayName(Component.text("TOP PHÚ HỘ (TOP 10)", NamedTextColor.GOLD));
            topMeta.lore(List.of(
                    Component.text("SỐ DƯ CỦA BẠN: $" + fmtBalance(bal), NamedTextColor.YELLOW),
                    Component.text("HẠNG HIỆN TẠI: #1", NamedTextColor.AQUA),
                    Component.text("- NHẤP ĐỂ XEM 10 NGƯỜI GIÀU NHẤT", NamedTextColor.GRAY)
            ));
            topBtn.setItemMeta(topMeta);
        }
        inv.setItem(36, topBtn);

        double rankMult = getRankBaseMultiplier(player);
        ItemStack sellBtn = new ItemStack(Material.EMERALD_BLOCK, 1);
        ItemMeta sellMeta = sellBtn.getItemMeta();
        if (sellMeta != null) {
            sellMeta.displayName(Component.text("MỞ MENU BÁN (/SELL)", NamedTextColor.GREEN));
            sellMeta.lore(List.of(
                    Component.text("HỆ SỐ RANK CƠ BẢN: x" + rankMult, NamedTextColor.AQUA),
                    Component.text("Số dư: $" + fmtBalance(bal), NamedTextColor.YELLOW),
                    Component.text("- NHẤP ĐỂ MỞ RƯƠNG BÁN 54 Ô", NamedTextColor.GRAY)
            ));
            sellBtn.setItemMeta(sellMeta);
        }
        inv.setItem(sellButtonSlot, sellBtn);

        player.openInventory(inv);
    }

    private void openTopRichGui(Player player) {
        Inventory inv = Bukkit.createInventory(player, 54, Component.text("TOP 10 NGƯỜI GIÀU NHẤT", NamedTextColor.GOLD));

        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        online.sort(Comparator.comparingDouble(this::getBalance).reversed());

        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21};
        for (int i = 0; i < slots.length; i++) {
            ItemStack entryItem = new ItemStack(i == 0 ? Material.DIAMOND_BLOCK : Material.GOLD_BLOCK, 1);
            ItemMeta meta = entryItem.getItemMeta();
            if (meta != null) {
                if (i < online.size()) {
                    Player p = online.get(i);
                    meta.displayName(Component.text("HẠNG #" + (i + 1) + " - " + p.getName(), NamedTextColor.YELLOW));
                    meta.lore(List.of(
                            Component.text("Số dư: $" + fmtBalance(getBalance(p)), NamedTextColor.GREEN)
                    ));
                } else {
                    meta.displayName(Component.text("HẠNG #" + (i + 1) + " - TRỐNG", NamedTextColor.GRAY));
                    meta.lore(List.of(Component.text("CHƯA CÓ DỮ LIỆU NGƯỜI CHƠI", NamedTextColor.DARK_GRAY)));
                }
                entryItem.setItemMeta(meta);
            }
            inv.setItem(slots[i], entryItem);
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

    private void openCategoryShop(Player player, ShopCategory category) {
        openCategoryMap.put(player.getUniqueId(), category);
        Inventory inv = Bukkit.createInventory(player, 54, Component.text("Shop - " + category.name(), NamedTextColor.GOLD));

        for (ShopItem shopItem : category.items()) {
            ItemStack stack = new ItemStack(shopItem.material(), 1);
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                List<Component> lore = new ArrayList<>();
                if (shopItem.buyPrice() >= 0) {
                    lore.add(Component.text("Giá mua: $" + fmtPrice(shopItem.buyPrice()), NamedTextColor.GREEN));
                }
                if (shopItem.sellPrice() >= 0) {
                    SellEntry entry = sellPriceLookup.get(shopItem.material());
                    String grp = entry != null ? entry.groupId() : "khoi";
                    double mult = getGroupMultiplier(player, grp);
                    double finalSell = Math.round(shopItem.sellPrice() * mult * 100.0) / 100.0;
                    lore.add(Component.text("Giá bán: $" + fmtPrice(finalSell) + " (x" + mult + ")", NamedTextColor.GOLD));
                }
                lore.add(Component.text("Nhấp để mua/bán số lượng", NamedTextColor.GRAY));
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

    private String buildProgressBar(int currentInStep, int totalStep) {
        double pct = Math.max(0.0, Math.min(100.0, (currentInStep * 100.0) / totalStep));
        int filled = (int) Math.round((pct / 100.0) * 16.0);
        return "||||||||||||||||".substring(0, filled) + "||||||||||||||||".substring(filled) + " " + String.format(Locale.US, "%.1f%%", pct);
    }

    private void refreshSellGui(Player player, Inventory inv) {
        UUID uuid = player.getUniqueId();
        refreshPlayerInventoryPrices(player);

        for (SellGroupDef g : sellGroups.values()) {
            double gMult = getGroupMultiplier(player, g.id());
            double nextMult = Math.round((gMult + upgradeStep) * 100.0) / 100.0;
            int soldCount = getGroupSoldCount(uuid, g.id());
            int inStep = soldCount % itemsPerStep;

            ItemStack icon = new ItemStack(g.icon(), 1);
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                meta.displayName(Component.text(g.name(), NamedTextColor.GOLD));
                meta.lore(List.of(
                        Component.text("HỆ SỐ TIẾP THEO: x" + nextMult, NamedTextColor.AQUA),
                        Component.text(buildProgressBar(inStep, itemsPerStep), NamedTextColor.YELLOW),
                        Component.text("Bán " + g.name().toLowerCase(Locale.ROOT) + " để nâng cấp hệ số bán của bạn", NamedTextColor.GRAY),
                        Component.text("- NHẤP ĐỂ XEM TIẾN TRÌNH", NamedTextColor.DARK_GRAY)
                ));
                icon.setItemMeta(meta);
            }
            inv.setItem(g.slot(), icon);
        }

        int totalQty = 0;
        double totalValue = 0.0;
        double activeMult = getRankBaseMultiplier(player);
        Map<String, Integer> qtyByGroup = new LinkedHashMap<>();
        Map<String, Double> valByGroup = new LinkedHashMap<>();

        for (int i = 0; i < inv.getSize(); i++) {
            if (isControlSlot(i)) continue;
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType() == Material.AIR) continue;

            ItemStack priced = applyPriceLore(player, item);
            inv.setItem(i, priced);

            SellEntry entry = sellPriceLookup.get(priced.getType());
            if (entry != null && entry.unitPrice() > 0) {
                int amt = priced.getAmount();
                double gMult = getGroupMultiplier(player, entry.groupId());
                activeMult = Math.max(activeMult, gMult);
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
                    Component.text("Nhấp để bán toàn bộ đồ bán được trong túi", NamedTextColor.GRAY)
            ));
            sellAllBtn.setItemMeta(sellAllMeta);
        }
        inv.setItem(sellAllSlot, sellAllBtn);

        ItemStack confirm = new ItemStack(Material.LIME_STAINED_GLASS_PANE, 1);
        ItemMeta meta = confirm.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("SELL ($" + fmtPrice(roundedTotal) + ")", NamedTextColor.GREEN));

            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("SỐ LƯỢNG: " + totalQty + " | HỆ SỐ: x" + activeMult, NamedTextColor.AQUA));
            lore.add(Component.text("NHẬN ĐƯỢC: $" + fmtPrice(roundedTotal), NamedTextColor.YELLOW));

            if (!qtyByGroup.isEmpty()) {
                for (Map.Entry<String, Integer> e : qtyByGroup.entrySet()) {
                    String gId = e.getKey();
                    SellGroupDef gDef = sellGroups.get(gId);
                    String gLabel = gDef != null ? gDef.name() : gId.toUpperCase(Locale.ROOT);
                    double gMult = getGroupMultiplier(player, gId);
                    double gMoney = Math.round(valByGroup.getOrDefault(gId, 0.0) * 100.0) / 100.0;
                    lore.add(Component.text(gLabel + ": " + e.getValue() + " (x" + gMult + ") -> $" + fmtPrice(gMoney), NamedTextColor.GREEN));
                }
            } else {
                lore.add(Component.text("Đặt đồ vào ô trống để bán", NamedTextColor.GRAY));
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

            ItemStack clean = stripPriceLore(item.clone());
            SellEntry entry = sellPriceLookup.get(clean.getType());
            if (entry != null && entry.unitPrice() > 0) {
                int amt = clean.getAmount();
                double gMult = getGroupMultiplier(player, entry.groupId());
                totalEarned += entry.unitPrice() * amt * gMult;
                totalSoldItems += amt;
                soldByGroup.merge(entry.groupId(), amt, Integer::sum);
                inv.setItem(i, null);
            } else {
                returnItemToPlayer(player, clean);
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

            ItemStack clean = stripPriceLore(item.clone());
            SellEntry entry = sellPriceLookup.get(clean.getType());
            if (entry != null && entry.unitPrice() > 0) {
                int amt = clean.getAmount();
                double gMult = getGroupMultiplier(player, entry.groupId());
                totalEarned += entry.unitPrice() * amt * gMult;
                totalSoldItems += amt;
                soldByGroup.merge(entry.groupId(), amt, Integer::sum);
                contents[i] = null;
            } else {
                contents[i] = clean;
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
                cleanPlayerInventoryLore(player);
                player.closeInventory();
            }
            return;
        }

        double earned = Math.round(rawEarned * 100.0) / 100.0;
        depositBalance(player, earned);
        recordGroupSales(player.getUniqueId(), soldByGroup);
        refreshPlayerInventoryPrices(player);

        player.sendMessage(Component.text(
                "Đã bán " + totalSoldItems + " vật phẩm, nhận $" + fmtPrice(earned) + "!",
                NamedTextColor.GOLD
        ));

        if (closeAfter) {
            sellingPlayers.remove(player.getUniqueId());
            cleanPlayerInventoryLore(player);
            player.closeInventory();
        }
    }

    private void returnItemToPlayer(Player player, ItemStack item) {
        ItemStack clean = stripPriceLore(item.clone());
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(clean);
        for (ItemStack drop : leftover.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), drop);
        }
    }

    @EventHandler
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        refreshPlayerInventoryPrices(player);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        String viewTitle = PlainTextComponentSerializer.plainText().serialize(event.getView().title());

        if (viewTitle.equals(mainTitle)) {
            event.setCancelled(true);
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;

            if (event.getRawSlot() == 36) {
                openTopRichGui(player);
                return;
            }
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

        if (viewTitle.equals("TOP 10 NGƯỜI GIÀU NHẤT")) {
            event.setCancelled(true);
            if (event.getRawSlot() == 49) {
                openMainShop(player);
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

            int qty = event.isShiftClick() ? 64 : 1;
            if (event.isLeftClick()) {
                if (matchedItem.buyPrice() < 0) return;
                double cost = Math.round(matchedItem.buyPrice() * qty * 100.0) / 100.0;
                if (!withdrawBalance(player, cost)) {
                    player.sendMessage(Component.text("Không đủ tiền! Số dư: $" + fmtBalance(getBalance(player)), NamedTextColor.RED));
                    return;
                }
                player.getInventory().addItem(new ItemStack(matchedItem.material(), qty));
                refreshPlayerInventoryPrices(player);
                player.sendMessage(Component.text("Đã mua " + qty + " " + matchedItem.material().name() + " (-$" + fmtPrice(cost) + ")", NamedTextColor.GREEN));
            } else if (event.isRightClick()) {
                if (matchedItem.sellPrice() < 0) return;
                ItemStack check = new ItemStack(matchedItem.material(), qty);
                if (!player.getInventory().containsAtLeast(check, qty)) {
                    player.sendMessage(Component.text("Bạn không đủ vật phẩm trong túi để bán!", NamedTextColor.RED));
                    return;
                }
                SellEntry entry = sellPriceLookup.get(matchedItem.material());
                String grp = entry != null ? entry.groupId() : "khoi";
                double mult = getGroupMultiplier(player, grp);
                double finalSell = Math.round(matchedItem.sellPrice() * qty * mult * 100.0) / 100.0;

                player.getInventory().removeItem(check);
                depositBalance(player, finalSell);
                recordGroupSales(player.getUniqueId(), Map.of(grp, qty));
                refreshPlayerInventoryPrices(player);
                player.sendMessage(Component.text("Đã bán " + qty + " " + matchedItem.material().name() + " (+$" + fmtPrice(finalSell) + " | x" + mult + ")", NamedTextColor.GOLD));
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
        openCategoryMap.remove(player.getUniqueId());
        cleanPlayerInventoryLore(player);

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
