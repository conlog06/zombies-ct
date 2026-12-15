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

    /** Map-Auswahl: beitreten, bei voller/laufender Partie warnen und Zuschauen anbieten. */
    public void openMaps(Player p) {
        java.util.List<Game> games = plugin.games().all();
        int rows = Math.max(3, Math.min(6, (games.size() + 8) / 7 + 2));
        Holder h = create(rows, "<pri><b>Map wählen");
        Game current = plugin.games().get(p);
        int[] slots = new int[rows * 9];
        int n = 0;
        for (int r = 1; r < rows - 1; r++) for (int c = 1; c < 8; c++) slots[n++] = r * 9 + c;
        for (int i = 0; i < games.size() && i < n; i++) {
            Game g = games.get(i);
            boolean mine = g == current;
            boolean open = g.joinable();
            boolean running = g.state() == Game.State.RUNNING;
            Material m = mine ? Material.LIGHT_BLUE_CONCRETE : switch (g.state()) {
                case WAITING -> open ? Material.LIME_CONCRETE : Material.ORANGE_CONCRETE;
                case COUNTDOWN -> open ? Material.YELLOW_CONCRETE : Material.ORANGE_CONCRETE;
                case RUNNING -> Material.RED_CONCRETE;
                case ENDING -> Material.GRAY_CONCRETE;
            };
            String state = mine ? "<info>● Du bist hier" : switch (g.state()) {
                case WAITING -> open ? "<ok>● Wartet auf Spieler" : "<acc>● Voll";
                case COUNTDOWN -> open ? "<acc>● Startet gleich" : "<acc>● Voll";
                case RUNNING -> "<bad>● Läuft <dim>(Runde " + g.round() + ")";
                case ENDING -> "<dim>● Endet gleich";
            };
            java.util.List<String> lore = new java.util.ArrayList<>();
            lore.add("<mut>Thema: <txt>" + Msg.esc(g.theme.name));
            lore.add("<mut>Spieler: <txt>" + g.playerCount() + "<dim>/</dim>" + g.maxPlayers() + (g.spectatorCount() > 0 ? " <dim>· 👁 " + g.spectatorCount() : ""));
            lore.add("<mut>Schwierigkeit: " + g.difficulty().color + g.difficulty().display);
            lore.add(state);
            lore.add("");
            if (mine) lore.add("<dim>Deine aktuelle Partie");
            else if (open) lore.add("<ok>» Klicke zum Beitreten");
            else if (g.state() != Game.State.ENDING) {
                lore.add("<bad>⚠ " + (running ? "Die Runde läuft schon." : "Diese Partie ist voll."));
                lore.add("<info>» Klicke zum Zuschauen");
            } else lore.add("<dim>Gleich wieder frei");
            ItemStack it = Items.of(m, "<txt><b>" + Msg.esc(g.map.display), lore.toArray(new String[0]));
            it.setAmount(Math.max(1, Math.min(64, g.playerCount())));
            h.inv.setItem(slots[i], it);
            h.actions.put(slots[i], pl -> {
                if (g == plugin.games().get(pl)) {
                    pl.closeInventory();
                    return;
                }
                if (g.joinable()) {
                    pl.closeInventory();
                    plugin.games().join(pl, g);
                } else if (g.state() != Game.State.ENDING) {
                    pl.closeInventory();
                    Msg.send(pl, "<acc>⚠ " + Msg.esc(g.map.display) + (g.state() == Game.State.RUNNING ? " läuft schon" : " ist voll") + " – du schaust zu.");
                    plugin.games().spectate(pl, g);
                } else pl.playSound(pl.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            });
        }
        p.openInventory(h.inv);
    }

    /** Kosmetik-Menü: Kill-Effekte (oben) und Schuss-Spuren (unten), Kauf mit LobbySystem-Coins. */
    public void openCosmetics(Player p) {
        var cos = plugin.cosmetics();
        Holder h = create(6, "<acc><b>Kosmetik");
        h.inv.setItem(4, Items.of(Material.SUNFLOWER, "<acc><b>Deine Coins", "<mut>Lade …"));
        plugin.lobbyBridge().coins(p.getUniqueId()).thenAccept(c -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.getOpenInventory().getTopInventory() == h.inv)
                h.inv.setItem(4, Items.of(Material.SUNFLOWER, "<acc><b>" + (c < 0 ? "?" : Msg.num(c)) + " Coins", "<mut>Coins verdienst du in allen Spielmodi")); 
        }));
        h.inv.setItem(9, Items.of(Material.DIAMOND_SWORD, "<pri><b>Kill-Effekte", "<mut>Erscheinen, wenn du einen Gegner tötest"));
        h.inv.setItem(36, Items.of(Material.CROSSBOW, "<pri><b>Schuss-Spuren", "<mut>Die Spur deiner Schüsse"));
        int ki = 10, ti = 37;
        for (var c : de.crafterteam.zombies.cosmetic.Cosmetics.Cosmetic.values()) {
            boolean kill = c.cat == de.crafterteam.zombies.cosmetic.Cosmetics.Category.KILL;
            int slot = kill ? ki++ : ti++;
            if (slot % 9 == 8) continue;
            boolean owns = cos.owns(p, c);
            boolean sel = cos.selected(p, c.cat) == c;
            ItemStack it = Items.of(c.icon, (sel ? "<ok><b>✔ " : owns ? "<txt><b>" : "<mut><b>") + c.name,
                    "<mut>" + c.desc, "",
                    sel ? "<ok>Ausgewählt <dim>– Klick zum Abwählen" : owns ? "<info>» Klick zum Auswählen" : "<acc>" + Msg.num(cos.price(c)) + " Coins <dim>– 2× klicken zum Kaufen");
            if (sel) it.editMeta(m -> m.setEnchantmentGlintOverride(true));
            h.inv.setItem(slot, it);
            h.actions.put(slot, pl -> cos.buy(pl, c, () -> openCosmetics(pl)));
        }
        h.inv.setItem(49, Items.of(Material.BARRIER, "<mut>Schließen"));
        h.actions.put(49, Player::closeInventory);
        p.openInventory(h.inv);
    }

    /** Erfolge-Übersicht. */
    public void openAchievements(Player p, java.util.UUID id, String name) {
        var list = de.crafterteam.zombies.progress.Progress.ACHIEVEMENTS;
        int rows = Math.min(6, (list.size() + 8) / 9 + 1);
        Holder h = create(rows, "<acc><b>Erfolge</b> <dim>– " + Msg.esc(name));
        int got = 0;
        for (int i = 0; i < list.size() && i < (rows - 1) * 9; i++) {
            var a = list.get(i);
            boolean has = plugin.progress().has(id, a.id());
            if (has) got++;
            h.inv.setItem(i, Items.of(has ? Material.GOLD_INGOT : Material.GRAY_DYE, (has ? "<acc><b>🏅 " : "<mut><b>") + a.name(),
                    "<mut>" + a.desc(), "", has ? "<ok>✔ Freigeschaltet" : "<dim>Belohnung: <acc>" + a.coins() + " Coins"));
        }
        h.inv.setItem((rows - 1) * 9 + 4, Items.of(Material.NETHER_STAR, "<acc><b>" + got + "/" + list.size() + " Erfolge"));
        p.openInventory(h.inv);
    }

    public void openDifficulty(Player p, Game g) {
        Holder h = create(5, "<pri><b>Partie einstellen");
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
        // Themen
        int ts = 28;
        for (var t : plugin.content().themes()) {
            if (ts > 34) break;
            boolean sel = g.theme == t;
            h.inv.setItem(ts, Items.of(sel ? Material.LIME_BANNER : Material.WHITE_BANNER, "<txt><b>Thema: " + Msg.esc(t.name),
                    "<mut>" + Msg.esc(t.description), sel ? "\n<ok>✔ Ausgewählt" : "\n<dim>Klicke zum Auswählen"));
            h.actions.put(ts, pl -> {
                if (g.state() == Game.State.WAITING || g.state() == Game.State.COUNTDOWN) g.setTheme(t);
                openDifficulty(pl, g);
            });
            ts++;
        }
        // Wochen-Challenge
        if (plugin.getConfig().getBoolean("weekly.enabled", true)) {
            var w = Game.Weekly.current();
            h.inv.setItem(22, Items.of(g.weekly() ? Material.ENCHANTED_GOLDEN_APPLE : Material.GOLDEN_APPLE,
                    "<acc><b>🏆 Wochen-Challenge: " + w.display, "<mut>" + w.desc, "<acc>+50 % Coins <dim>· eigene Wochen-Bestenliste",
                    g.weekly() ? "\n<ok>✔ Aktiv <dim>– Klick zum Ausschalten" : "\n<dim>Klick zum Aktivieren"));
            h.actions.put(22, pl -> {
                if (g.state() == Game.State.WAITING || g.state() == Game.State.COUNTDOWN) g.setWeekly(!g.weekly());
                openDifficulty(pl, g);
            });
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
