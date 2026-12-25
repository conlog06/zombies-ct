package de.crafterteam.zombies.map;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.content.Perk;
import de.crafterteam.zombies.content.Weapon;
import de.crafterteam.zombies.util.Items;
import de.crafterteam.zombies.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Map-Editor im Spiel (/zsetup editor): Werkzeuge in der Hotbar statt Befehle tippen.
 * Jedes Werkzeug ruft intern den passenden /zsetup-Befehl auf.
 */
public final class Editor implements Listener {

    private final ZombiesPlugin plugin;
    private final Map<UUID, String> room = new HashMap<>();

    public Editor(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    private static final class Holder implements InventoryHolder {
        Inventory inv;
        final Map<Integer, Consumer<Player>> actions = new HashMap<>();

        @Override
        public @NotNull Inventory getInventory() {
            return inv;
        }
    }

    private Holder gui(int rows, String title) {
        Holder h = new Holder();
        h.inv = Bukkit.createInventory(h, rows * 9, Msg.mm(title));
        return h;
    }

    private static ItemStack tool(Material m, String name, String... lore) {
        return Items.tag(Items.of(m, name, lore), "zedit");
    }

    public void give(Player p) {
        var inv = p.getInventory();
        inv.clear();
        p.performCommand("zsetup wand");
        inv.setItem(1, tool(Material.BOOK, "<pri><b>Raum wählen", "<mut>Rechtsklick: Raum für Fenster/Türen wählen"));
        inv.setItem(2, tool(Material.OAK_SLAB, "<pri><b>Fenster anlegen", "<mut>1. Barrikade mit dem Stab markieren", "<mut>2. DRAUSSEN hinstellen (Spawn)", "<mut>3. Rechtsklick"));
        inv.setItem(3, tool(Material.OAK_TRAPDOOR, "<pri><b>Fenster-Innenpunkt", "<mut>Innen vor das Fenster stellen + Rechtsklick", "<dim>(nächstes Fenster)"));
        inv.setItem(4, tool(Material.IRON_DOOR, "<pri><b>Tür anlegen", "<mut>Türblöcke markieren, dann Rechtsklick", "<mut>→ zweiten Raum & Preis wählen"));
        inv.setItem(5, tool(Material.EMERALD, "<pri><b>Shop setzen", "<mut>Auf den Shop-Block schauen + Rechtsklick"));
        inv.setItem(6, tool(Material.RED_BED, "<pri><b>Spawn setzen", "<mut>Rechtsklick: Spawn der Map hier"));
        inv.setItem(7, tool(Material.ENDER_EYE, "<pri><b>Anzeigen", "<mut>Fenster, Türen & Shops 30 s sichtbar"));
        inv.setItem(8, tool(Material.WRITABLE_BOOK, "<ok><b>Speichern & Prüfen", "<mut>Speichert und zeigt, was noch fehlt"));
        Msg.send(p, "<ok>Map-Editor aktiv. <mut>Raum: <txt>" + room.getOrDefault(p.getUniqueId(), "–") + " <dim>(Buch zum Wählen)");
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        ItemStack it = p.getInventory().getItemInMainHand();
        if (!"zedit".equals(Items.tag(it)) || !p.hasPermission("zombies.admin")) return;
        e.setCancelled(true);
        String r = room.get(p.getUniqueId());
        switch (it.getType()) {
            case BOOK -> openRooms(p);
            case OAK_SLAB -> {
                if (r == null) openRooms(p);
                else p.performCommand("zsetup window " + r);
            }
            case OAK_TRAPDOOR -> {
                ZMap m = map(p);
                if (m == null) return;
                ZMap.Window best = null;
                double bd = Double.MAX_VALUE;
                for (ZMap.Window w : m.windows.values()) {
                    double d = w.center(p.getWorld()).distanceSquared(p.getLocation());
                    if (d < bd) {
                        bd = d;
                        best = w;
                    }
                }
                if (best == null || bd > 64) Msg.send(p, "<bad>Kein Fenster in der Nähe.");
                else p.performCommand("zsetup windowinside " + best.id);
            }
            case IRON_DOOR -> {
                if (r == null) openRooms(p);
                else openDoor(p, r);
            }
            case EMERALD -> openShopTypes(p);
            case RED_BED -> p.performCommand("zsetup setspawn");
            case ENDER_EYE -> p.performCommand("zsetup show");
            case WRITABLE_BOOK -> {
                p.performCommand("zsetup save");
                p.performCommand("zsetup info");
            }
            default -> {
            }
        }
    }

    private ZMap map(Player p) {
        String id = plugin.setup() == null ? null : plugin.setup().selected(p);
        ZMap m = id == null ? null : plugin.maps().get(id);
        if (m == null) Msg.send(p, "<bad>Keine Map gewählt. <mut>/zsetup select <map>");
        return m;
    }

    private void openRooms(Player p) {
        ZMap m = map(p);
        if (m == null) return;
        Holder h = gui(6, "<pri><b>Raum wählen");
        int i = 0;
        for (ZMap.Room r : m.rooms.values()) {
            if (i >= 45) break;
            boolean sel = r.id.equals(room.get(p.getUniqueId()));
            h.inv.setItem(i, Items.of(sel ? Material.LIME_CONCRETE : Material.WHITE_CONCRETE, "<txt><b>" + Msg.esc(r.name), "<dim>" + r.id));
            h.actions.put(i, pl -> {
                room.put(pl.getUniqueId(), r.id);
                pl.closeInventory();
                Msg.send(pl, "<ok>Raum: <txt>" + Msg.esc(r.name));
            });
            i++;
        }
        h.inv.setItem(49, Items.of(Material.WRITABLE_BOOK, "<acc><b>Neuer Raum", "<mut>Klick → Befehl vorschlagen"));
        h.actions.put(49, pl -> {
            pl.closeInventory();
            pl.sendMessage(Msg.mm("<click:suggest_command:'/zsetup room '><acc>[Klick] <mut>/zsetup room <id> <Anzeigename></click>"));
        });
        p.openInventory(h.inv);
    }

    private void openDoor(Player p, String a) {
        ZMap m = map(p);
        if (m == null) return;
        Holder h = gui(6, "<pri><b>Tür: " + Msg.esc(a) + " ↔ ?");
        int i = 0;
        for (ZMap.Room r : m.rooms.values()) {
            if (r.id.equals(a) || i >= 45) continue;
            int slot = i++;
            h.inv.setItem(slot, Items.of(Material.IRON_DOOR, "<txt><b>" + Msg.esc(r.name), "<mut>Links: 750 · Rechts: 1.000 · Shift: 1.500 Gold"));
            h.actions.put(slot, pl -> {
                pl.closeInventory();
                int price = lastClick.getOrDefault(pl.getUniqueId(), 750);
                pl.performCommand("zsetup door " + a + " " + r.id + " " + price);
            });
        }
        p.openInventory(h.inv);
    }

    private void openShopTypes(Player p) {
        Holder h = gui(3, "<pri><b>Shop-Typ");
        ZMap.ShopType[] types = ZMap.ShopType.values();
        for (int i = 0; i < types.length; i++) {
            ZMap.ShopType t = types[i];
            h.inv.setItem(9 + i, Items.of(icon(t), "<txt><b>" + t.name(), "<mut>Klick zum Wählen"));
            h.actions.put(9 + i, pl -> {
                List<String> args = switch (t) {
                    case WEAPON -> Weapon.all().stream().map(Weapon::id).toList();
                    case PERK -> java.util.Arrays.stream(Perk.values()).map(x -> x.name().toLowerCase()).toList();
                    case ARMOR -> List.of("leather_upper", "leather_lower", "gold_upper", "gold_lower", "iron_upper", "iron_lower", "diamond_upper", "diamond_lower");
                    case TRAP -> List.of("strom", "feuer");
                    default -> List.of();
                };
                if (args.isEmpty()) {
                    pl.closeInventory();
                    pl.performCommand("zsetup shop " + t.name().toLowerCase());
                } else openArgs(pl, t, args);
            });
        }
        p.openInventory(h.inv);
    }

    private void openArgs(Player p, ZMap.ShopType t, List<String> args) {
        Holder h = gui(Math.min(6, (args.size() + 8) / 9 + 1), "<pri><b>" + t.name());
        for (int i = 0; i < args.size() && i < 45; i++) {
            String a = args.get(i);
            h.inv.setItem(i, Items.of(icon(t), "<txt><b>" + a, "<mut>Standardpreis", "<dim>Preis ändern: /zsetup shop " + t.name().toLowerCase() + " " + a + " <preis>"));
            h.actions.put(i, pl -> {
                pl.closeInventory();
                pl.performCommand("zsetup shop " + t.name().toLowerCase() + " " + a);
            });
        }
        p.openInventory(h.inv);
    }

    private static Material icon(ZMap.ShopType t) {
        return switch (t) {
            case WEAPON -> Material.IRON_HOE;
            case ARMOR -> Material.IRON_CHESTPLATE;
            case PERK -> Material.POTION;
            case POWER -> Material.LEVER;
            case ULTIMATE -> Material.ANVIL;
            case TEAM -> Material.BEACON;
            case LUCKY -> Material.CHEST;
            case UPGRADE -> Material.SMITHING_TABLE;
            case TRAP -> Material.LODESTONE;
        };
    }

    private final Map<UUID, Integer> lastClick = new HashMap<>();

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        lastClick.put(p.getUniqueId(), e.isShiftClick() ? 1500 : e.isRightClick() ? 1000 : 750);
        Consumer<Player> a = h.actions.get(e.getRawSlot());
        if (a != null) a.accept(p);
    }
}
