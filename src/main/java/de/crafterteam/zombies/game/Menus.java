package de.crafterteam.zombies.game;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.util.Items;
import de.crafterteam.zombies.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.function.Consumer;

/** Kleine Menüs: Team-Maschine & Schwierigkeit. */
public final class Menus implements Listener {

    private final ZombiesPlugin plugin;

    public Menus(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    private static final class Holder implements InventoryHolder {
        final java.util.Map<Integer, Consumer<Player>> actions = new java.util.HashMap<>();
        Inventory inv;

        @Override
        public @NotNull Inventory getInventory() {
            return inv;
        }
    }

    private Holder create(int rows, String title) {
        Holder h = new Holder();
        h.inv = Bukkit.createInventory(h, rows * 9, Msg.mm(title));
        ItemStack fill = Items.of(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < rows * 9; i++) h.inv.setItem(i, fill);
        return h;
    }

    public void openTeam(Player p, Game g, ZPlayer z) {
        Holder h = create(3, "<dark_aqua><b>Team-Maschine");
        int ammo = plugin.getConfig().getInt("prices.ammo-supply", 1000);
        int revive = plugin.getConfig().getInt("prices.full-revive", 2000);
        int dragon = g.dragonPrice();
        Location machine = p.getLocation();
        h.inv.setItem(11, Items.icon("ammo", Material.ARROW, "<info><b>Munitionsnachschub",
                "<mut>Volle Munition für <txt>alle</txt> Spieler", "", "<g>" + Msg.num(ammo) + " Gold"));
        h.actions.put(11, pl -> buy(pl, g, ammo, () -> {
            g.ammoSupply();
            g.broadcast("<info>" + Msg.esc(z.name) + " hat Munitionsnachschub gekauft!");
        }));
        h.inv.setItem(13, Items.icon("revive", Material.TOTEM_OF_UNDYING, "<ok><b>Volle Wiederbelebung",
                "<mut>Belebt alle Spieler am Boden", "<mut>und holt Gestorbene sofort zurück", "", "<g>" + Msg.num(revive) + " Gold"));
        h.actions.put(13, pl -> buy(pl, g, revive, () -> {
            g.reviveAll();
            g.broadcast("<ok>" + Msg.esc(z.name) + " hat alle wiederbelebt!");
        }));
        h.inv.setItem(15, Items.icon("dragon", Material.DRAGON_HEAD, "<light_purple><b>Drachenzorn",
                "<mut>Vernichtet nach kurzer Zeit alle Gegner", "<mut>im Umkreis von 15 Blöcken", "<dim>Bosse erleiden 15 % Schaden",
                "", "<g>" + Msg.num(dragon) + " Gold <dim>(wird teurer)"));
        h.actions.put(15, pl -> buy(pl, g, g.dragonPrice(), () -> {
            g.dragonsWrath(machine);
            g.broadcast("<light_purple>" + Msg.esc(z.name) + " entfesselt den Drachenzorn!");
        }));
        p.openInventory(h.inv);
    }

    private void buy(Player p, Game g, int price, Runnable action) {
        ZPlayer z = g.zp(p);
        if (z == null || g.state() != Game.State.RUNNING) return;
        p.closeInventory();
        if (z.gold < price) {
            g.notEnough(p, price - z.gold);
            return;
        }
        z.gold -= price;
        action.run();
        p.playSound(p.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.2f);
    }

    public void openDifficulty(Player p, Game g) {
        Holder h = create(3, "<pri><b>Schwierigkeit");
        int slot = 11;
        for (Game.Difficulty d : Game.Difficulty.values()) {
            Material m = switch (d) {
                case NORMAL -> Material.LIME_DYE;
                case SCHWER -> Material.ORANGE_DYE;
                case HOELLE -> Material.RED_DYE;
            };
            h.inv.setItem(slot, Items.of(m, d.color + "<b>" + d.display,
                    "<mut>Gegner-Leben: <txt>×" + d.health, "<mut>Gegner-Schaden: <txt>×" + d.damage,
                    g.difficulty() == d ? "\n<ok>✔ Ausgewählt" : "\n<dim>Klicke zum Auswählen"));
            h.actions.put(slot, pl -> {
                if (g.state() == Game.State.WAITING || g.state() == Game.State.COUNTDOWN) g.setDifficulty(d);
                pl.closeInventory();
            });
            slot += 2;
        }
        p.openInventory(h.inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != e.getInventory() || !(e.getWhoClicked() instanceof Player p)) return;
        Consumer<Player> a = h.actions.get(e.getRawSlot());
        if (a != null) a.accept(p);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }
}
