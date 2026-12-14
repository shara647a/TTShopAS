package com.marz.customshop.config;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class ShopConfigManager {

    public record ShopItem(String id, int slot, Material material, double buyPrice, double sellPrice) {}
    public record ShopCategory(String id, int slot, Material icon, String name, List<String> lore, List<ShopItem> items) {}
    public record SellGroup(String id, int slot, Material icon, String name) {}
    public record SellEntry(double unitPrice, String groupId) {}

    private final JavaPlugin plugin;
    private FileConfiguration shopConfig;

    private String mainTitle;
    private String sellTitle;
    private String topTitle;
    private int topSlot;
    private int sellButtonSlot;
    private int confirmSellSlot;
    private String msgNoSellable;

    private double defaultMultiplier;
    private int itemsPerStep;
    private double upgradeStep;
    private double maxUpgrade;

    private final Map<String, Double> rankMultipliers = new LinkedHashMap<>();
    private final Map<String, SellGroup> sellGroups = new LinkedHashMap<>();
    private final Map<String, ShopCategory> categories = new LinkedHashMap<>();
    private final Map<Material, SellEntry> sellLookup = new HashMap<>();

    public ShopConfigManager(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        File file = new File(plugin.getDataFolder(), "shop.yml");
        if (!file.exists()) {
            plugin.saveResource("shop.yml", false);
        }
        this.shopConfig = YamlConfiguration.loadConfiguration(file);

        this.mainTitle = shopConfig.getString("settings.main-title", "Cửa Hàng (SHOP)");
        this.sellTitle = shopConfig.getString("settings.sell-title", "ĐẶT VẬT PHẨM VÀO ĐÂY ĐỂ BÁN");
        this.topTitle = shopConfig.getString("settings.top-title", "TOP 10 NGƯỜI GIÀU NHẤT");
        this.topSlot = clamp(shopConfig.getInt("settings.top-slot", 36));
        this.sellButtonSlot = clamp(shopConfig.getInt("settings.sell-button-slot", 49));
        this.confirmSellSlot = clamp(shopConfig.getInt("settings.confirm-sell-slot", 53));
        this.msgNoSellable = shopConfig.getString("settings.msg-no-sellable", "[SHOP] Không có đồ bán được.");

        this.defaultMultiplier = shopConfig.getDouble("multiplier.default", 1.0);
        this.itemsPerStep = Math.max(1, shopConfig.getInt("multiplier.items-per-step", 256));
        this.upgradeStep = Math.max(0.0, shopConfig.getDouble("multiplier.upgrade-step", 0.05));
        this.maxUpgrade = Math.max(0.0, shopConfig.getDouble("multiplier.max-upgrade", 0.50));

        rankMultipliers.clear();
        ConfigurationSection rankSec = shopConfig.getConfigurationSection("multiplier.ranks");
        if (rankSec != null) {
            for (String k : rankSec.getKeys(false)) {
                rankMultipliers.put(k.toLowerCase(Locale.ROOT), rankSec.getDouble(k, 1.0));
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
                sellGroups.put(gId, new SellGroup(
                        gId,
                        clamp(g.getInt("slot", 46)),
                        icon,
                        g.getString("name", gId)
                ));
            }
        }

        categories.clear();
        sellLookup.clear();

        ConfigurationSection sellSec = shopConfig.getConfigurationSection("sell-prices");
        if (sellSec != null) {
            for (String key : sellSec.getKeys(false)) {
                Material mat = Material.matchMaterial(key.toUpperCase(Locale.ROOT));
                if (mat == null || mat == Material.AIR) continue;
                String raw = sellSec.getString(key, "");
                String[] parts = raw.split("\\|");
                try {
                    double price = Double.parseDouble(parts[0].trim());
                    String grp = parts.length > 1 ? parts[1].trim().toLowerCase(Locale.ROOT) : "khoi";
                    if (price >= 0) {
                        sellLookup.put(mat, new SellEntry(price, grp));
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }

        ConfigurationSection catSec = shopConfig.getConfigurationSection("categories");
        if (catSec == null) return;

        for (String catId : catSec.getKeys(false)) {
            ConfigurationSection sec = catSec.getConfigurationSection(catId);
            if (sec == null) continue;
            int slot = clamp(sec.getInt("slot", 10));
            Material icon = Material.matchMaterial(sec.getString("icon", "CHEST"));
            if (icon == null || icon == Material.AIR) icon = Material.CHEST;
            String name = sec.getString("name", catId);
            List<String> lore = sec.getStringList("lore");

            List<ShopItem> items = new ArrayList<>();
            ConfigurationSection itemSec = sec.getConfigurationSection("items");
            if (itemSec != null) {
                for (String itemId : itemSec.getKeys(false)) {
                    ConfigurationSection iSec = itemSec.getConfigurationSection(itemId);
                    if (iSec == null) continue;
                    int iSlot = clamp(iSec.getInt("slot", 10));
                    Material mat = Material.matchMaterial(iSec.getString("material", "STONE"));
                    if (mat == null || mat == Material.AIR) continue;
                    double buy = iSec.getDouble("buy", -1.0);
                    double sell = iSec.getDouble("sell", -1.0);
                    if (buy > 0 && sell >= buy * 0.5) {
                        sell = Math.round((buy * 0.45) * 100.0) / 100.0;
                    }
                    items.add(new ShopItem(itemId, iSlot, mat, buy, sell));
                    if (sell >= 0 && !sellLookup.containsKey(mat)) {
                        sellLookup.put(mat, new SellEntry(sell, "khoi"));
                    }
                }
            }
            categories.put(catId, new ShopCategory(catId, slot, icon, name, lore, items));
        }
    }

    private int clamp(int slot) {
        return Math.max(0, Math.min(53, slot));
    }

    public double getRankMultiplier(Player player) {
        double base = defaultMultiplier;
        for (Map.Entry<String, Double> e : rankMultipliers.entrySet()) {
            if (player.hasPermission("customshop.multiplier." + e.getKey())) {
                base = Math.max(base, e.getValue());
            }
        }
        return base;
    }

    public int getGroupSold(UUID uuid, String groupId) {
        return plugin.getConfig().getInt("group-sold." + uuid + "." + groupId, 0);
    }

    public double getGroupBonus(UUID uuid, String groupId) {
        int steps = getGroupSold(uuid, groupId) / itemsPerStep;
        return Math.min(maxUpgrade, Math.round(steps * upgradeStep * 100.0) / 100.0);
    }

    public double getEffectiveMultiplier(Player player, String groupId) {
        return Math.round((getRankMultiplier(player) + getGroupBonus(player.getUniqueId(), groupId)) * 100.0) / 100.0;
    }

    public void recordGroupSales(UUID uuid, Map<String, Integer> soldByGroup) {
        if (soldByGroup.isEmpty()) return;
        for (Map.Entry<String, Integer> e : soldByGroup.entrySet()) {
            String path = "group-sold." + uuid + "." + e.getKey();
            plugin.getConfig().set(path, plugin.getConfig().getInt(path, 0) + e.getValue());
        }
        plugin.saveConfig();
    }

    public boolean isSellControlSlot(int slot) {
        if (slot == confirmSellSlot) return true;
        for (SellGroup g : sellGroups.values()) {
            if (g.slot() == slot) return true;
        }
        return false;
    }

    public String getMainTitle() { return mainTitle; }
    public String getSellTitle() { return sellTitle; }
    public String getTopTitle() { return topTitle; }
    public int getTopSlot() { return topSlot; }
    public int getSellButtonSlot() { return sellButtonSlot; }
    public int getConfirmSellSlot() { return confirmSellSlot; }
    public String getMsgNoSellable() { return msgNoSellable; }
    public int getItemsPerStep() { return itemsPerStep; }
    public double getUpgradeStep() { return upgradeStep; }
    public Map<String, SellGroup> getSellGroups() { return sellGroups; }
    public Map<String, ShopCategory> getCategories() { return categories; }
    public Map<Material, SellEntry> getSellLookup() { return sellLookup; }
}
