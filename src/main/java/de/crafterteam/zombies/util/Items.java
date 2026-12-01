package de.crafterteam.zombies.util;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Equippable;
import net.kyori.adventure.key.Key;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;

/** Item-Bau: eigene Modelle aus dem Zombies-Pack (Namespace "zombies"), PDC-Markierungen, Mob-Skins. */
public final class Items {

    public static final String NS = "zombies";
    public static NamespacedKey TAG;

    private Items() {
    }

    public static void init(Plugin plugin) {
        TAG = new NamespacedKey(plugin, "item");
    }

    public static ItemStack of(Material m, String name, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Msg.item(name));
        if (lore.length > 0) {
            List<net.kyori.adventure.text.Component> l = new ArrayList<>();
            for (String s : lore) for (String line : s.split("\n")) l.add(Msg.item(line));
            meta.lore(l);
        }
        meta.addItemFlags(ItemFlag.values());
        meta.setUnbreakable(true);
        it.setItemMeta(meta);
        return it;
    }

    /** Eigenes Modell aus dem Pack setzen (ohne Pack: Original-Material). */
    public static ItemStack model(ItemStack it, String model) {
        ItemMeta meta = it.getItemMeta();
        meta.setItemModel(new NamespacedKey(NS, model));
        it.setItemMeta(meta);
        return it;
    }

    public static ItemStack tag(ItemStack it, String value) {
        ItemMeta meta = it.getItemMeta();
        meta.getPersistentDataContainer().set(TAG, PersistentDataType.STRING, value);
        it.setItemMeta(meta);
        return it;
    }

    public static String tag(ItemStack it) {
        if (it == null || it.getType().isAir() || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(TAG, PersistentDataType.STRING);
    }

    /** Icon (z. B. für Menüs / schwebende Anzeigen) – Papier mit Pack-Modell. */
    public static ItemStack icon(String model, Material fallback, String name, String... lore) {
        return model(of(fallback, name, lore), model);
    }

    /**
     * Unsichtbares Träger-Item mit eigenem Equipment-Asset: so bekommt jeder Mob-Typ einen kompletten eigenen Skin
     * (assets/zombies/equipment/&lt;texture&gt;.json im Pack).
     */
    public static ItemStack skin(String texture, EquipmentSlot slot) {
        ItemStack it = ItemStack.of(Material.PAPER);
        it.setData(DataComponentTypes.EQUIPPABLE, Equippable.equippable(slot).assetId(Key.key(NS, texture)).build());
        return it;
    }
}
