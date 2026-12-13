package com.marz.shopsell;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.*;

public class ShopAndSellPlugin extends JavaPlugin implements Listener {

    private record ShopItem(String id, int slot, Material material, double buyPrice, double sellPrice) {}
    private record ShopCategory(String id, int slot, Material icon, String name, List<String> lore, List<ShopItem> items) {}

    private File shopFile;
    private FileConfiguration shopConfig;

    private String mainTitle;
    private String sellTitle;
    private double startBalance;
    private int sellButtonSlot;
    private int confirmSellSlot;
    private int sellAllSlot;
    private String msgNoSellable;

    private double defaultMultiplier;
    private double upgradeStep;
    private double maxUpgrade;
    private final Map<String, Double> rankMultipliers = new LinkedHashMap<>();

    private final Map<String, ShopCategory> categories = new LinkedHashMap<>();
    private final Map<Material, Double> sellPriceLookup = new HashMap<>();
    private final Set<UUID> sellingPlayers = new HashSet<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadShopConfig();
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("ShopAndSell 1.2.0 da khoi dong tren Paper 26.2!");
    }

    @Override
    public void onDisable() {
        saveConfig();
    }

    private void loadShopConfig() {
        shopFile = new File(getDataFolder(), "shop.yml");
        if (!shopFile.exists()) {
            saveResource("shop.yml", false);
        }
        shopConfig = YamlConfiguration.loadConfiguration(shopFile);

        mainTitle = shopConfig.getString("settings.main-title", "Cửa Hàng (SHOP)");
        sellTitle = shopConfig.getString("settings.sell-title", "ĐẶT VẬT PHẨM VÀO ĐÂY ĐỂ BÁN");
        startBalance = shopConfig.getDouble("settings.start-balance", 500.0);
        sellButtonSlot = clampSlot(shopConfig.getInt("settings.sell-button-slot", 49));
        confirmSellSlot = clampSlot(shopConfig.getInt("settings.confirm-sell-slot", 53));
        sellAllSlot = clampSlot(shopConfig.getInt("settings.sell-all-slot", 45));
        msgNoSellable = shopConfig.getString("settings.msg-no-sellable", "Không có đồ bán được.");

        defaultMultiplier = shopConfig.getDouble("multiplier.default", 1.0);
        upgradeStep = Math.max(0.0, shopConfig.getDouble("multiplier.upgrade-step", 0.05));
        maxUpgrade = Math.max(0.0, shopConfig.getDouble("multiplier.max-upgrade", 2.0));

        rankMultipliers.clear();
        ConfigurationSection rankSec = shopConfig.getConfigurationSection("multiplier.ranks");
        if (rankSec != null) {
            for (String key : rankSec.getKeys(false)) {
                rankMultipliers.put(key.toLowerCase(Locale.ROOT), rankSec.getDouble(key, 1.0));
            }
        }

        categories.clear();
        sellPriceLookup.clear();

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

                    items.add(new ShopItem(itemId, iSlot, mat, buy, sell));
                    if (sell > 0) {
                        sellPriceLookup.put(mat, sell);
                    }
                }
            }

            categories.put(catId, new ShopCategory(catId, slot, icon, name, lore, items));
        }
    }

    private int clampSlot(int slot) {
        return Math.max(0, Math.min(53, slot));
    }

    private double getBalance(UUID uuid) {
        FileConfiguration cfg = getConfig();
        String path = "balances." + uuid;
        if (!cfg.contains(path)) {
            cfg.set(path, startBalance);
            saveConfig();
        }
        return cfg.getDouble(path);
    }

    private void setBalance(UUID uuid, double amount) {
        getConfig().set("balances." + uuid, Math.max(0.0, amount));
        saveConfig();
    }

    private double getPlayerUpgradeBonus(UUID uuid) {
        return Math.min(maxUpgrade, getConfig().getDouble("upgrades." + uuid, 0.0));
    }

    private void addPlayerUpgradeBonus(UUID uuid, int soldCount) {
        if (upgradeStep <= 0 || soldCount <= 0) return;
        double current = getPlayerUpgradeBonus(uuid);
        double next = Math.min(maxUpgrade, current + upgradeStep);
        getConfig().set("upgrades." + uuid, Math.round(next * 100.0) / 100.0);
        saveConfig();
    }

    private double getEffectiveMultiplier(Player player) {
        double base = defaultMultiplier;
        for (Map.Entry<String, Double> entry : rankMultipliers.entrySet()) {
            if (player.hasPermission("shopandsell.multiplier." + entry.getKey())) {
                base = Math.max(base, entry.getValue());
            }
        }
        return Math.round((base + getPlayerUpgradeBonus(player.getUniqueId())) * 100.0) / 100.0;
    }

    private void openMainShop(Player player) {
        Inventory inv = Bukkit.createInventory(player, 54, Component.text(mainTitle, NamedTextColor.DARK_GREEN));

        for (ShopCategory cat : categories.values()) {
            ItemStack icon = new ItemStack(cat.icon(), 1);
            ItemMeta meta = icon.getItemMeta();
            meta.displayName(Component.text(cat.name(), NamedTextColor.GOLD));
            List<Component> loreLines = new ArrayList<>();
            for (String line : cat.lore()) {
                loreLines.add(Component.text(line, NamedTextColor.GRAY));
            }
            meta.lore(loreLines);
            icon.setItemMeta(meta);
            inv.setItem(cat.slot(), icon);
        }

        double mult = getEffectiveMultiplier(player);
        ItemStack sellBtn = new ItemStack(Material.EMERALD_BLOCK, 1);
        ItemMeta sellMeta = sellBtn.getItemMeta();
        sellMeta.displayName(Component.text("MỞ MENU BÁN (/SELL)", NamedTextColor.GREEN));
        sellMeta.lore(List.of(
                Component.text("HỆ SỐ RANK/BOOSTER: x" + mult, NamedTextColor.AQUA),
                Component.text("Số dư: " + getBalance(player.getUniqueId()) + "$", NamedTextColor.YELLOW),
                Component.text("- NHẤP ĐỂ MỞ RƯƠNG BÁN 54 Ô", NamedTextColor.GRAY)
        ));
        sellBtn.setItemMeta(sellMeta);
        inv.setItem(sellButtonSlot, sellBtn);

        player.openInventory(inv);
    }

    private void openCategoryShop(Player player, ShopCategory category) {
        String title = "Shop - " + category.name();
        Inventory inv = Bukkit.createInventory(player, 54, Component.text(title, NamedTextColor.GOLD));
        double mult = getEffectiveMultiplier(player);

        for (ShopItem shopItem : category.items()) {
            ItemStack stack = new ItemStack(shopItem.material(), 1);
            ItemMeta meta = stack.getItemMeta();
            List<Component> lore = new ArrayList<>();
            if (shopItem.buyPrice() >= 0) {
                lore.add(Component.text("Chuột trái: Mua (" + shopItem.buyPrice() + "$)", NamedTextColor.GREEN));
            } else {
                lore.add(Component.text("Chuột trái: Không bán mua", NamedTextColor.RED));
            }
            if (shopItem.sellPrice() >= 0) {
                double finalSell = Math.round(shopItem.sellPrice() * mult * 100.0) / 100.0;
                lore.add(Component.text("Chuột phải: Bán 1 (" + finalSell + "$ | x" + mult + ")", NamedTextColor.GOLD));
            } else {
                lore.add(Component.text("Chuột phải: Không thu mua", NamedTextColor.RED));
            }
            meta.lore(lore);
            stack.setItemMeta(meta);
            inv.setItem(shopItem.slot(), stack);
        }

        ItemStack back = new ItemStack(Material.BARRIER, 1);
        ItemMeta backMeta = back.getItemMeta();
        backMeta.displayName(Component.text("Quay lại Shop chính", NamedTextColor.RED));
        back.setItemMeta(backMeta);
        inv.setItem(49, back);

        player.openInventory(inv);
    }

    private void openSellGui(Player player) {
        Inventory inv = Bukkit.createInventory(player, 54, Component.text(sellTitle, NamedTextColor.DARK_AQUA));
        double mult = getEffectiveMultiplier(player);

        ItemStack sellAllBtn = new ItemStack(Material.GOLD_INGOT, 1);
        ItemMeta sellAllMeta = sellAllBtn.getItemMeta();
        sellAllMeta.displayName(Component.text("BÁN TẤT CẢ TÚI ĐỒ", NamedTextColor.GOLD));
        sellAllMeta.lore(List.of(
                Component.text("Hệ số hiện tại: x" + mult, NamedTextColor.AQUA),
                Component.text("Nhấp để bán toàn bộ đồ có giá trong túi", NamedTextColor.GRAY)
        ));
        sellAllBtn.setItemMeta(sellAllMeta);
        inv.setItem(sellAllSlot, sellAllBtn);

        ItemStack confirm = new ItemStack(Material.LIME_STAINED_GLASS_PANE, 1);
        ItemMeta meta = confirm.getItemMeta();
        meta.displayName(Component.text("XÁC NHẬN BÁN ĐỒ", NamedTextColor.GREEN));
        meta.lore(List.of(
                Component.text("Hệ số hiện tại: x" + mult, NamedTextColor.AQUA),
                Component.text("Bỏ vật phẩm vào ô trống rồi bấm", NamedTextColor.GRAY)
        ));
        confirm.setItemMeta(meta);
        inv.setItem(confirmSellSlot, confirm);

        sellingPlayers.add(player.getUniqueId());
        player.openInventory(inv);
    }

    private void sellFromGui(Player player, Inventory inv, boolean closeAfter) {
        double rawTotal = 0.0;
        int totalSoldItems = 0;

        for (int i = 0; i < inv.getSize(); i++) {
            if (i == confirmSellSlot || i == sellAllSlot) continue;
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType() == Material.AIR) continue;

            Double unitPrice = sellPriceLookup.get(item.getType());
            if (unitPrice != null && unitPrice > 0) {
                rawTotal += unitPrice * item.getAmount();
                totalSoldItems += item.getAmount();
                inv.setItem(i, null);
            } else {
                returnItemToPlayer(player, item);
                inv.setItem(i, null);
            }
        }

        finishSale(player, rawTotal, totalSoldItems, closeAfter);
    }

    private void sellAllInventory(Player player, boolean closeAfter) {
        double rawTotal = 0.0;
        int totalSoldItems = 0;

        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType() == Material.AIR) continue;

            Double unitPrice = sellPriceLookup.get(item.getType());
            if (unitPrice != null && unitPrice > 0) {
                rawTotal += unitPrice * item.getAmount();
                totalSoldItems += item.getAmount();
                contents[i] = null;
            }
        }
        player.getInventory().setStorageContents(contents);

        finishSale(player, rawTotal, totalSoldItems, closeAfter);
    }

    private void finishSale(Player player, double rawTotal, int totalSoldItems, boolean closeAfter) {
        if (totalSoldItems <= 0) {
            player.sendMessage(Component.text(msgNoSellable, NamedTextColor.RED));
            if (closeAfter) {
                sellingPlayers.remove(player.getUniqueId());
                player.closeInventory();
            }
            return;
        }

        double mult = getEffectiveMultiplier(player);
        double earned = Math.round(rawTotal * mult * 100.0) / 100.0;

        UUID uuid = player.getUniqueId();
        setBalance(uuid, getBalance(uuid) + earned);
        addPlayerUpgradeBonus(uuid, totalSoldItems);

        player.sendMessage(Component.text(
                "Đã bán " + totalSoldItems + " vật phẩm (x" + mult + "), nhận " + earned + "$!",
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

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        String viewTitle = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(event.getView().title());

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

        if (viewTitle.startsWith("Shop - ")) {
            event.setCancelled(true);
            ItemStack clicked = event.getCurrentItem();
            if (clicked == null || clicked.getType() == Material.AIR) return;

            if (event.getRawSlot() == 49 && clicked.getType() == Material.BARRIER) {
                openMainShop(player);
                return;
            }

            String catName = viewTitle.substring("Shop - ".length());
            ShopCategory matchedCat = categories.values().stream()
                    .filter(c -> c.name().equals(catName))
                    .findFirst()
                    .orElse(null);
            if (matchedCat == null) return;

            ShopItem matchedItem = matchedCat.items().stream()
                    .filter(it -> it.slot() == event.getRawSlot())
                    .findFirst()
                    .orElse(null);
            if (matchedItem == null) return;

            UUID uuid = player.getUniqueId();
            double balance = getBalance(uuid);
            double mult = getEffectiveMultiplier(player);

            if (event.isLeftClick()) {
                if (matchedItem.buyPrice() < 0) {
                    player.sendMessage(Component.text("Vật phẩm này không hỗ trợ mua!", NamedTextColor.RED));
                    return;
                }
                if (balance < matchedItem.buyPrice()) {
                    player.sendMessage(Component.text("Không đủ tiền! Số dư: " + balance + "$", NamedTextColor.RED));
                    return;
                }
                setBalance(uuid, balance - matchedItem.buyPrice());
                player.getInventory().addItem(new ItemStack(matchedItem.material(), 1));
                player.sendMessage(Component.text("Đã mua 1 " + matchedItem.material().name() + " (-" + matchedItem.buyPrice() + "$)", NamedTextColor.GREEN));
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
                double finalSell = Math.round(matchedItem.sellPrice() * mult * 100.0) / 100.0;
                player.getInventory().removeItem(target);
                setBalance(uuid, balance + finalSell);
                player.sendMessage(Component.text("Đã bán 1 " + matchedItem.material().name() + " (+" + finalSell + "$ | x" + mult + ")", NamedTextColor.GOLD));
            }
            return;
        }

        if (viewTitle.equals(sellTitle)) {
            if (event.getClickedInventory() != null && event.getClickedInventory().equals(event.getView().getTopInventory())) {
                int slot = event.getSlot();
                if (slot == confirmSellSlot) {
                    event.setCancelled(true);
                    sellFromGui(player, event.getView().getTopInventory(), true);
                } else if (slot == sellAllSlot) {
                    event.setCancelled(true);
                    sellAllInventory(player, true);
                }
            }
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        if (!sellingPlayers.remove(player.getUniqueId())) return;

        Inventory top = event.getInventory();
        for (int i = 0; i < top.getSize(); i++) {
            if (i == confirmSellSlot || i == sellAllSlot) continue;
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
