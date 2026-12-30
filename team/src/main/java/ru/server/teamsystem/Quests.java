package ru.server.teamsystem;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

/** Награды за очки команды и дополнительные способы их заработать. */
final class Quests implements Listener {
    private record Tier(int points, int eggs, Map<Material, Integer> items) {}

    private static Map<Material, Integer> items(Object... pairs) {
        Map<Material, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((Material) pairs[i], (Integer) pairs[i + 1]);
        return map;
    }

    private static final List<Tier> TIERS = List.of(
        new Tier(250, 0, items(Material.IRON_INGOT, 12, Material.GOLD_INGOT, 4)),
        new Tier(425, 0, items(Material.DIAMOND, 1, Material.COBWEB, 4, Material.GOLD_INGOT, 8)),
        new Tier(555, 10, items(Material.DIAMOND, 2, Material.WIND_CHARGE, 10, Material.OBSIDIAN, 6)),
        new Tier(700, 0, items(Material.DIAMOND, 5, Material.WIND_CHARGE, 16, Material.NETHERITE_SCRAP, 1, Material.GOLD_INGOT, 6)),
        new Tier(888, 30, items(Material.DIAMOND, 12, Material.WIND_CHARGE, 20, Material.NETHERITE_INGOT, 1,
                Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, 1, Material.OBSIDIAN, 12)),
        new Tier(1000, 50, items(Material.DIAMOND, 16, Material.NETHERITE_INGOT, 2, Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, 1,
                Material.ENCHANTED_GOLDEN_APPLE, 1, Material.TOTEM_OF_UNDYING, 1, Material.WIND_CHARGE, 32)));
    private static final int[] SLOTS = {10, 11, 12, 14, 15, 16};

    private static final Map<Material, String> NAMES = Map.ofEntries(
        Map.entry(Material.IRON_INGOT, "Железный слиток"), Map.entry(Material.GOLD_INGOT, "Золотой слиток"),
        Map.entry(Material.DIAMOND, "Алмаз"), Map.entry(Material.COBWEB, "Паутина"),
        Map.entry(Material.WIND_CHARGE, "Заряд ветра"), Map.entry(Material.OBSIDIAN, "Обсидиан"),
        Map.entry(Material.NETHERITE_SCRAP, "Незеритовый обломок"), Map.entry(Material.NETHERITE_INGOT, "Незеритовый слиток"),
        Map.entry(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, "Незеритовое улучшение"),
        Map.entry(Material.ENCHANTED_GOLDEN_APPLE, "Зачарованное яблоко"), Map.entry(Material.TOTEM_OF_UNDYING, "Тотем бессмертия"),
        Map.entry(Material.ELYTRA, "Элитры"), Map.entry(Material.NETHER_STAR, "Звезда Незера"),
        Map.entry(Material.TRIDENT, "Трезубец"), Map.entry(Material.HEART_OF_THE_SEA, "Сердце моря"),
        Map.entry(Material.SHULKER_SHELL, "Панцирь шалкера"), Map.entry(Material.BREEZE_ROD, "Стержень вихря"),
        Map.entry(Material.BLAZE_ROD, "Огненный стержень"), Map.entry(Material.DRAGON_EGG, "Яйцо дракона"));

    // очки за переплавку (за штуку), ломание и первую находку
    private static final Map<Material, Integer> SMELT = items(Material.IRON_INGOT, 1, Material.GOLD_INGOT, 2, Material.NETHERITE_SCRAP, 10);
    private static final Map<Material, Integer> BREAK = items(Material.DIAMOND_ORE, 4, Material.DEEPSLATE_DIAMOND_ORE, 4,
        Material.EMERALD_ORE, 5, Material.DEEPSLATE_EMERALD_ORE, 5, Material.ANCIENT_DEBRIS, 8);
    private static final Map<Material, Integer> FIRST = items(Material.ENDER_PEARL, 5, Material.BLAZE_ROD, 8, Material.DIAMOND, 10,
        Material.BREEZE_ROD, 10, Material.HEART_OF_THE_SEA, 15, Material.SHULKER_SHELL, 15, Material.TOTEM_OF_UNDYING, 20,
        Material.NETHERITE_INGOT, 25, Material.TRIDENT, 30, Material.NETHER_STAR, 40, Material.ELYTRA, 50, Material.DRAGON_EGG, 100);

    private static final class Holder implements InventoryHolder {
        Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    private final TeamSystem plugin;
    Quests(TeamSystem plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimer(plugin, () -> Bukkit.getOnlinePlayers().forEach(this::checkFirst), 40, 40);
    }

    private static String color(String s) { return ChatColor.translateAlternateColorCodes('&', s); }

    private static ItemStack icon(Material m, String name, List<String> lore, boolean glow) {
        ItemStack it = new ItemStack(m);
        var meta = it.getItemMeta();
        meta.setDisplayName(color(name));
        meta.setLore(lore.stream().map(Quests::color).toList());
        if (glow) meta.setEnchantmentGlintOverride(true);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        it.setItemMeta(meta);
        return it;
    }

    private List<Integer> claimed(Player p) { return plugin.getConfig().getIntegerList("claimed." + p.getUniqueId()); }

    void open(Player p) {
        int points = plugin.pointsOf(p.getUniqueId());
        if (points < 0) { p.sendMessage(color("&cСначала создай команду или вступи в неё.")); return; }
        Holder h = new Holder();
        h.inv = Bukkit.createInventory(h, 36, color("&8✦ Награды клана ✦"));
        ItemStack dark = icon(Material.BLACK_STAINED_GLASS_PANE, " ", List.of(), false);
        ItemStack accent = icon(Material.CYAN_STAINED_GLASS_PANE, " ", List.of(), false);
        for (int i = 0; i < 36; i++) h.inv.setItem(i, i < 9 || i >= 27 ? accent : dark);
        h.inv.setItem(4, icon(Material.NETHER_STAR, "&b&lОчки клана: &e&l" + points, List.of("&7Нажми на полное ведро,", "&7чтобы забрать награду"), true));
        List<Integer> taken = claimed(p);
        for (int i = 0; i < TIERS.size(); i++) {
            Tier t = TIERS.get(i);
            boolean done = points >= t.points(), got = taken.contains(t.points());
            List<String> lore = new ArrayList<>();
            lore.add("&8&m                         ");
            t.items().forEach((m, n) -> lore.add("&7▪ &f" + NAMES.get(m) + " &bx" + n));
            if (t.eggs() > 0) lore.add("&7▪ &eЯички x" + t.eggs());
            lore.add("&8&m                         ");
            int filled = Math.min(20, points * 20 / t.points());
            lore.add("&b" + "|".repeat(filled) + "&8" + "|".repeat(20 - filled) + " &7" + Math.min(points, t.points()) + "/" + t.points());
            lore.add(got ? "&a✔ Уже получено" : done ? "&e▶ Нажми, чтобы забрать" : "&c✖ Ещё не выполнено");
            String title = (i == TIERS.size() - 1 ? "&6&lФинальная награда" : "&b&lНаграда " + (i + 1)) + " &7— " + t.points() + " очков";
            h.inv.setItem(SLOTS[i], icon(done ? Material.WATER_BUCKET : Material.BUCKET, title, lore, done && !got));
        }
        h.inv.setItem(27, icon(Material.KNOWLEDGE_BOOK, "&e&lЗа что дают очки", guide(), true));
        p.openInventory(h.inv);
        p.playSound(p, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
    }

    private List<String> guide() {
        List<String> l = new ArrayList<>();
        l.add("&bБои: &fигрок 15, мобы от 1 до 100");
        l.add("&bДостижения: &f5");
        l.add("&bПереплавка &7(за штуку):");
        l.add("&7 Железо 1, Золото 2, Незер. обломок 10");
        l.add("&bЛомание &7(без шёлкового касания):");
        l.add("&7 Алмазная руда 4, Изумрудная 5");
        l.add("&7 Древние обломки 8");
        l.add("&bПервая находка &7(раз на игрока):");
        FIRST.forEach((m, n) -> l.add("&7 " + NAMES.get(m) + " &f+" + n));
        return l;
    }

    private void claim(Player p, Tier t) {
        int points = plugin.pointsOf(p.getUniqueId());
        List<Integer> taken = claimed(p);
        if (points < t.points() || taken.contains(t.points())) { p.playSound(p, Sound.ENTITY_VILLAGER_NO, 1f, 1f); return; }
        if (t.eggs() > 0 && !Bukkit.getPluginManager().isPluginEnabled("EggCore")) {
            p.sendMessage(color("&cПлагин яичек сейчас не работает, попробуй позже."));
            return;
        }
        taken.add(t.points());
        plugin.getConfig().set("claimed." + p.getUniqueId(), taken);
        plugin.saveConfig();
        t.items().forEach((m, n) -> {
            // по одной стопке допустимого размера, что не влезло — падает под ноги
            for (int left = n; left > 0; left -= m.getMaxStackSize())
                p.getInventory().addItem(new ItemStack(m, Math.min(left, m.getMaxStackSize()))).values()
                    .forEach(rest -> p.getWorld().dropItem(p.getLocation(), rest));
        });
        CommandSender console = Bukkit.getConsoleSender();
        if (t.eggs() > 0) Bukkit.dispatchCommand(console, "egg give " + p.getName() + " " + t.eggs());
        p.playSound(p, Sound.UI_TOAST_CHALLENGE_COMPLETE, .8f, 1.2f);
        p.sendMessage(color("&aНаграда за " + t.points() + " очков получена!"));
    }

    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        for (int i = 0; i < SLOTS.length; i++)
            if (SLOTS[i] == e.getRawSlot()) {
                Tier t = TIERS.get(i);
                Bukkit.getScheduler().runTask(plugin, () -> { claim(p, t); open(p); });
            }
    }

    @EventHandler public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    private void checkFirst(Player p) {
        if (plugin.pointsOf(p.getUniqueId()) < 0 || p.getGameMode() == GameMode.CREATIVE) return;
        String path = "found." + p.getUniqueId();
        List<String> found = plugin.getConfig().getStringList(path);
        for (ItemStack it : p.getInventory().getContents()) {
            if (it == null || !FIRST.containsKey(it.getType()) || found.contains(it.getType().name())) continue;
            found.add(it.getType().name());
            plugin.getConfig().set(path, found);
            int n = FIRST.get(it.getType());
            plugin.addPoints(p, n);
            p.sendMessage(color("&bПервая находка: &f" + NAMES.get(it.getType()) + " &e+" + n + " очков"));
        }
    }

    @EventHandler public void onSmelt(FurnaceExtractEvent e) {
        plugin.addPoints(e.getPlayer(), SMELT.getOrDefault(e.getItemType(), 0) * e.getItemAmount());
    }

    private NamespacedKey placed(Block b) {
        return new NamespacedKey(plugin, "p_" + b.getX() + "_" + b.getY() + "_" + b.getZ());
    }

    // поставленные игроком блоки помечаются, чтобы очки нельзя было накрутить
    @EventHandler(ignoreCancelled = true) public void onPlace(BlockPlaceEvent e) {
        Block b = e.getBlock();
        if (BREAK.containsKey(b.getType())) b.getChunk().getPersistentDataContainer().set(placed(b), PersistentDataType.BOOLEAN, true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        Integer n = BREAK.get(b.getType());
        if (n == null) return;
        var data = b.getChunk().getPersistentDataContainer();
        if (data.has(placed(b))) { data.remove(placed(b)); return; }
        Player p = e.getPlayer();
        if (p.getGameMode() == GameMode.CREATIVE || p.getInventory().getItemInMainHand().containsEnchantment(Enchantment.SILK_TOUCH)) return;
        plugin.addPoints(p, n);
    }
}
