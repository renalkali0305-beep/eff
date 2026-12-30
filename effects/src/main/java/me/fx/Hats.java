package me.fx;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;

/** Шляпа — отдельный объект, «сидящий» на игроке: слот шлема не занимает и защиты не даёт. */
class Hats implements Listener {
    private final EggEffects plugin;
    private final Map<UUID, ItemDisplay> worn = new HashMap<>();
    private final Map<UUID, String> models = new HashMap<>();
    private final Map<UUID, String> trying = new HashMap<>();
    Hats(EggEffects plugin) { this.plugin = plugin; }

    static ItemStack stack(String model) {
        ItemStack it = new ItemStack(Material.PAPER);
        var meta = it.getItemMeta();
        meta.setItemModel(new NamespacedKey("waterbuck", model));
        it.setItemMeta(meta);
        return it;
    }

    void tryOn(Player p, String model) {
        trying.put(p.getUniqueId(), model);
        p.sendMessage("Примерка на 5 секунд — нажми F5.");
        Bukkit.getScheduler().runTaskLater(plugin, () -> trying.remove(p.getUniqueId(), model), 100);
    }

    private NamespacedKey tag() { return new NamespacedKey(plugin, "hat"); }

    private boolean isHat(ItemStack it) {
        return it != null && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(tag());
    }

    private String modelOf(ItemStack it) { return isHat(it) ? it.getItemMeta().getPersistentDataContainer().get(tag(), PersistentDataType.STRING) : null; }

    private boolean carries(Player p, String model) {
        for (ItemStack it : p.getInventory().getContents()) if (model.equals(modelOf(it))) return true;
        return model.equals(modelOf(p.getItemOnCursor()));
    }

    /** Убирает старую шляпу и выдаёт выбранную: на голову, а если там броня — в инвентарь. */
    void equip(Player p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) if (isHat(inv.getItem(i))) inv.setItem(i, null);
        if (isHat(p.getItemOnCursor())) p.setItemOnCursor(null);
        String model = plugin.data.getString(p.getUniqueId() + ".hat");
        if (model == null) return;
        ItemStack it = stack(model);
        var meta = it.getItemMeta();
        meta.displayName(Component.text(NAMES.getOrDefault(model, model), NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false));
        meta.getPersistentDataContainer().set(tag(), PersistentDataType.STRING, model);
        meta.setMaxStackSize(1);
        // настоящий шлем: надевается на голову, даёт броню и скрытую «Защиту»
        var equippable = meta.getEquippable();
        equippable.setSlot(EquipmentSlot.HEAD);
        meta.setEquippable(equippable);
        meta.addAttributeModifier(Attribute.ARMOR, new AttributeModifier(new NamespacedKey(plugin, "hat_armor"),
            plugin.getConfig().getDouble("hat-armor"), AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.HEAD));
        int protection = plugin.getConfig().getInt("hat-protection");
        if (protection > 0) meta.addEnchant(Enchantment.PROTECTION, protection, true);
        meta.setEnchantmentGlintOverride(false);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES);
        it.setItemMeta(meta);
        ItemStack old = inv.getHelmet();
        if (old == null || old.isEmpty()) inv.setHelmet(it);
        else if (inv.firstEmpty() >= 0) { inv.addItem(old); inv.setHelmet(it); } // прежний шлем уходит в инвентарь
        else p.sendMessage("Освободи место в инвентаре и выбери шляпу ещё раз.");
    }

    private static final Map<String, String> NAMES = Map.ofEntries(Map.entry("pirate", "Пиратская шляпа"),
        Map.entry("santa", "Новогодний колпак"), Map.entry("crown", "Корона"), Map.entry("tophat", "Цилиндр"),
        Map.entry("wizard", "Шляпа волшебника"), Map.entry("glasses", "Очки на лбу"), Map.entry("duck", "Уточка"),
        Map.entry("ushanka", "Зимняя ушанка"), Map.entry("unicorn", "Рог единорога"), Map.entry("frog", "Шапка-лягушка"),
        Map.entry("chef", "Поварской колпак"));

    /** После входа и возрождения: выдать шляпу, если её нет. */
    private void restore(Player p) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            String model = plugin.data.getString(p.getUniqueId() + ".hat");
            if (p.isOnline() && model != null && !carries(p, model)) equip(p);
        }, 10);
    }

    @EventHandler public void onJoinHat(PlayerJoinEvent e) { restore(e.getPlayer()); }
    @EventHandler public void onRespawn(PlayerRespawnEvent e) { restore(e.getPlayer()); }
    @EventHandler public void onDrop(PlayerDropItemEvent e) { if (isHat(e.getItemDrop().getItemStack())) e.setCancelled(true); }

    // шляпу нельзя сложить в сундук и размножить
    @EventHandler public void onMove(InventoryClickEvent e) {
        if (e.getView().getTopInventory().getType() == InventoryType.CRAFTING) return;
        ItemStack swap = e.getHotbarButton() >= 0 ? e.getWhoClicked().getInventory().getItem(e.getHotbarButton()) : null;
        if (isHat(e.getCurrentItem()) || isHat(e.getCursor()) || isHat(swap)) e.setCancelled(true);
    }

    void tick() { Bukkit.getOnlinePlayers().forEach(this::update); }

    private void update(Player p) {
        UUID id = p.getUniqueId();
        String model = trying.get(id);
        if (model == null) {
            String chosen = plugin.data.getString(id + ".hat");
            // на голове сама шляпа или она снята совсем — отдельный объект не нужен
            if (chosen != null && !chosen.equals(modelOf(p.getInventory().getHelmet())) && carries(p, chosen)
                    && p.getInventory().getHelmet() != null) model = chosen;
        }
        if (model == null || p.isDead() || p.getGameMode() == GameMode.SPECTATOR
                || p.hasPotionEffect(PotionEffectType.INVISIBILITY)) { remove(id); return; }
        ItemDisplay hat = worn.get(id);
        if (hat == null || !hat.isValid() || !p.getPassengers().contains(hat) || !model.equals(models.get(id))) {
            remove(id);
            String shown = model;
            float y = (float) plugin.getConfig().getDouble("hat-height");
            hat = p.getWorld().spawn(p.getLocation(), ItemDisplay.class, d -> {
                d.setItemStack(stack(shown));
                d.setPersistent(false);
                d.setTransformation(new Transformation(new Vector3f(0, y, 0), new Quaternionf(), new Vector3f(.94f, .94f, .94f), new Quaternionf()));
            });
            p.addPassenger(hat);
            if (!plugin.getConfig().getBoolean("hats-visible-to-self")) p.hideEntity(plugin, hat);
            worn.put(id, hat);
            models.put(id, model);
        }
        hat.setRotation(p.getLocation().getYaw(), 0);
    }

    private void remove(UUID id) {
        ItemDisplay hat = worn.remove(id);
        if (hat != null) hat.remove();
    }

    void clear() { new ArrayList<>(worn.keySet()).forEach(this::remove); }

    // пассажиры мешают телепортации, поэтому снимаем шляпу — через тик она вернётся
    @EventHandler(priority = EventPriority.LOWEST) public void onTeleport(PlayerTeleportEvent e) { remove(e.getPlayer().getUniqueId()); }
    @EventHandler public void onDeath(PlayerDeathEvent e) {
        remove(e.getEntity().getUniqueId());
        e.getDrops().removeIf(this::isHat);
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) { remove(e.getPlayer().getUniqueId()); trying.remove(e.getPlayer().getUniqueId()); }
}
