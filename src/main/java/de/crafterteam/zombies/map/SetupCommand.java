package de.crafterteam.zombies.map;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.content.Perk;
import de.crafterteam.zombies.content.Theme;
import de.crafterteam.zombies.content.Weapon;
import de.crafterteam.zombies.util.Items;
import de.crafterteam.zombies.util.Loc;
import de.crafterteam.zombies.util.Msg;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** /zsetup – Maps einrichten (Auswahl-Stab: Linksklick Pos1, Rechtsklick Pos2). */
public final class SetupCommand implements TabExecutor, Listener {

    private static final List<String> SUBS = List.of("wand", "create", "generate", "select", "list", "info", "setspawn", "display",
            "room", "startroom", "door", "window", "windowinside", "shop", "remove", "rounds", "players", "tp", "save", "reload", "delete", "import", "show", "elevator");

    private final ZombiesPlugin plugin;
    private final Map<UUID, String> selected = new HashMap<>();
    private final Map<UUID, Vector[]> selection = new HashMap<>();

    public SetupCommand(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    private ZMap map(Player p) {
        ZMap m = plugin.maps().get(selected.get(p.getUniqueId()));
        if (m == null) Msg.send(p, "<bad>Keine Map gewählt. <mut>/zsetup select <map> oder /zsetup create <map> <thema>");
        return m;
    }

    private void save(Player p, ZMap m) {
        if (plugin.maps().save(m)) Msg.send(p, "<dim>Gespeichert. <mut>Mit <txt>/zsetup reload</txt> werden die Partien neu geladen.");
    }

    private Vector[] sel(Player p) {
        Vector[] s = selection.get(p.getUniqueId());
        if (s == null || s[0] == null || s[1] == null) {
            Msg.send(p, "<bad>Markiere zuerst einen Bereich mit dem Stab <mut>(/zsetup wand)");
            return null;
        }
        return new Vector[]{Vector.getMinimum(s[0], s[1]), Vector.getMaximum(s[0], s[1])};
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, String @NotNull [] a) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Nur für Spieler.");
            return true;
        }
        if (!p.hasPermission("zombies.admin")) {
            Msg.send(p, "<bad>Dazu hast du keine Rechte.");
            return true;
        }
        if (a.length == 0) {
            help(p);
            return true;
        }
        switch (a[0].toLowerCase()) {
            case "wand" -> {
                p.getInventory().addItem(Items.tag(Items.of(Material.BLAZE_ROD, "<acc><b>Zombies-Auswahl",
                        "<mut>Linksklick: Pos1", "<mut>Rechtsklick: Pos2"), "wand"));
                Msg.send(p, "<ok>Auswahl-Stab erhalten.");
            }
            case "create" -> {
                if (a.length < 3) {
                    Msg.send(p, "<mut>/zsetup create <id> <thema> <dim>(Themen: " + themes() + ")");
                    return true;
                }
                if (plugin.maps().get(a[1]) != null) {
                    Msg.send(p, "<bad>Die Map gibt es schon.");
                    return true;
                }
                if (plugin.content().theme(a[2]) == null) {
                    Msg.send(p, "<bad>Unbekanntes Thema. <mut>Verfügbar: " + themes());
                    return true;
                }
                ZMap m = new ZMap(a[1].toLowerCase());
                m.theme = a[2].toLowerCase();
                m.world = p.getWorld().getName();
                m.display = a[1];
                m.rooms.put("start", new ZMap.Room("start", "Start"));
                plugin.maps().add(m);
                selected.put(p.getUniqueId(), m.id);
                save(p, m);
                Msg.send(p, "<ok>Map <txt>" + m.id + "</txt> angelegt (Welt " + m.world + "). <mut>Weiter: /zsetup setspawn, room, door, window, shop");
            }
            case "generate" -> {
                if (a.length < 3) {
                    Msg.send(p, "<mut>/zsetup generate <id> <thema> <dim>– baut eine spielfertige Demo-Map (ca. 45×45) an deiner Position");
                    return true;
                }
                if (plugin.maps().get(a[1]) != null) {
                    Msg.send(p, "<bad>Die Map gibt es schon.");
                    return true;
                }
                if (plugin.content().theme(a[2]) == null) {
                    Msg.send(p, "<bad>Unbekanntes Thema. <mut>Verfügbar: " + themes());
                    return true;
                }
                ZMap m = new MapGenerator(p.getLocation(), a[2]).build(a[1].toLowerCase(), a[2]);
                plugin.maps().add(m);
                selected.put(p.getUniqueId(), m.id);
                plugin.maps().save(m);
                p.teleport(m.spawn());
                Msg.send(p, "<ok>Demo-Map <txt>" + m.id + "</txt> gebaut: 4 Räume, " + m.doors.size() + " Türen, " + m.windows.size()
                        + " Fenster, " + m.shops.size() + " Shops. <mut>/zsetup reload zum Spielen.");
            }
            case "import" -> {
                if (a.length < 2 || !MapImporter.TEMPLATES.contains(a[1].toLowerCase())) {
                    Msg.send(p, "<mut>/zsetup import <vorlage> [weltordner] <dim>– Vorlagen: " + String.join(", ", MapImporter.TEMPLATES));
                    p.sendMessage(Msg.mm(" <mut>Einkaufszentrum: Weltordner (z. B. <txt>Zombies</txt>) in den Server-Ordner legen."));
                    return true;
                }
                String id = a[1].toLowerCase();
                String worldName = a.length > 2 ? a[2] : plugin.getConfig().getString("import.world-folder", "Zombies");
                org.bukkit.configuration.file.YamlConfiguration tpl = MapImporter.template(plugin, id);
                if (tpl == null) {
                    Msg.send(p, "<bad>Vorlage fehlt im Plugin.");
                    return true;
                }
                World w = de.crafterteam.zombies.util.Worlds.find(worldName);
                if (w == null) {
                    // Alten Spielstand finden – auch wenn er im falschen Ordner (world/dimensions/minecraft/) liegt
                    try {
                        String moved = de.crafterteam.zombies.util.Worlds.rescue(worldName, "Zombies_Map_NecroAestasia", "Zombies_Map_NecroAestasia-main");
                        if (moved != null && !moved.isEmpty()) Msg.send(p, "<mut>" + Msg.esc(moved) + ".");
                    } catch (java.io.IOException ex) {
                        Msg.send(p, "<bad>Ordner konnte nicht verschoben werden: " + Msg.esc(ex.getMessage()));
                        return true;
                    }
                    if (!de.crafterteam.zombies.util.Worlds.exists(worldName)) {
                        Msg.send(p, "<bad>Weltordner <txt>" + Msg.esc(worldName) + "</txt> nicht gefunden.");
                        p.sendMessage(Msg.mm(" <mut>Lege den Ordner aus der ZIP (der mit <txt>level.dat</txt> und <txt>region/</txt>) direkt in den Server-Ordner,"));
                        p.sendMessage(Msg.mm(" <mut>also neben den Ordner <txt>world</txt> – nicht nach world/dimensions. Name egal: Zombies oder Zombies_Map_NecroAestasia."));
                        return true;
                    }
                    Msg.send(p, "<mut>Lade & konvertiere Welt " + Msg.esc(worldName) + " … <dim>(alte Welten brauchen beim ersten Mal etwas)");
                    w = de.crafterteam.zombies.util.Worlds.load(worldName);
                    if (w == null) {
                        Msg.send(p, "<bad>Welt konnte nicht geladen werden – siehe Konsole.");
                        return true;
                    }
                }
                if (plugin.maps().get(id) != null && !(a.length > 3 && a[3].equalsIgnoreCase("neu"))) {
                    Msg.send(p, "<bad>Map " + id + " ist schon eingerichtet. <mut>Neu importieren: /zsetup import " + id + " " + worldName + " neu");
                    return true;
                }
                int edits = MapImporter.applyEdits(w, tpl.getStringList("edits"));
                ZMap m = MapImporter.build(id, tpl, w);
                w.save();
                plugin.maps().add(m);
                plugin.maps().save(m);
                selected.put(p.getUniqueId(), m.id);
                Msg.send(p, "<ok>Map <txt>" + Msg.esc(m.display) + "</txt> importiert: " + m.rooms.size() + " Räume, " + m.doors.size() + " Türen, "
                        + m.windows.size() + " Fenster, " + m.shops.size() + " Shops <dim>(" + edits + " Bau-Änderungen)");
                plugin.reloadAll();
                if (m.spawn() != null) p.teleport(m.spawn());
                Msg.send(p, m.playable() ? "<ok>Spielbereit! <mut>/zombies join " + m.id : "<bad>Noch nicht spielbar: " + Msg.esc(m.problems()));
            }
            case "elevator" -> {
                ZMap m = map(p);
                if (m == null) return true;
                if (a.length < 3 || !m.rooms.containsKey(a[2].toLowerCase())) {
                    Msg.send(p, "<mut>/zsetup elevator <aufzug-id> <raum> [Name] <dim>– auf die Aufzugstür schauen, davor stehen (= Ankunft)");
                    return true;
                }
                Block door = p.getTargetBlockExact(5);
                if (door == null) {
                    Msg.send(p, "<bad>Schaue auf die Aufzugstür.");
                    return true;
                }
                ZMap.Elevator e = m.elevators.computeIfAbsent(a[1].toLowerCase(), ZMap.Elevator::new);
                if (e.name == null) e.name = "Aufzug";
                ZMap.Stop st = new ZMap.Stop();
                st.room = a[2].toLowerCase();
                st.name = a.length > 3 ? String.join(" ", Arrays.copyOfRange(a, 3, a.length)) : m.rooms.get(st.room).name;
                st.door = door.getLocation().toVector();
                st.stand = Loc.str(p.getLocation());
                e.stops.add(st);
                save(p, m);
                Msg.send(p, "<ok>Haltestelle " + e.stops.size() + " für <txt>" + e.id + "</txt> gesetzt" + (e.stops.size() < 2 ? " <mut>– mind. 2 nötig" : "") + ".");
            }
            case "show" -> {
                ZMap m = map(p);
                if (m == null) return true;
                World w = m.bukkitWorld();
                if (w == null) return true;
                Msg.send(p, "<mut>30 s Anzeige: <bad>rot</bad> = Gegner-Spawn, <ok>grün</ok> = Innenpunkt, <acc>gelb</acc> = Shop, "
                        + "<info>blau</info> = Tür. <dim>Fenster-IDs stehen im Chat bei /zsetup info.");
                org.bukkit.Particle.DustOptions red = new org.bukkit.Particle.DustOptions(org.bukkit.Color.RED, 1.6f),
                        green = new org.bukkit.Particle.DustOptions(org.bukkit.Color.LIME, 1.6f),
                        yellow = new org.bukkit.Particle.DustOptions(org.bukkit.Color.YELLOW, 1.6f),
                        blue = new org.bukkit.Particle.DustOptions(org.bukkit.Color.AQUA, 1.6f);
                new org.bukkit.scheduler.BukkitRunnable() {
                    int t;

                    @Override
                    public void run() {
                        if (++t > 30 || !p.isOnline()) {
                            cancel();
                            return;
                        }
                        for (ZMap.Window win : m.windows.values()) {
                            Location s1 = Loc.parse(w, win.spawn), i1 = Loc.parse(w, win.inside);
                            if (s1 != null) p.spawnParticle(org.bukkit.Particle.DUST, s1.clone().add(0, 1, 0), 6, 0.2, 0.5, 0.2, red);
                            if (i1 != null) p.spawnParticle(org.bukkit.Particle.DUST, i1.clone().add(0, 1, 0), 6, 0.2, 0.5, 0.2, green);
                            if (s1 != null && i1 != null) {
                                Vector d = i1.toVector().subtract(s1.toVector());
                                for (double k = 0; k <= 1; k += 0.1)
                                    p.spawnParticle(org.bukkit.Particle.DUST, s1.clone().add(d.clone().multiply(k)).add(0, 1, 0), 1, 0, 0, 0, yellow);
                            }
                        }
                        for (ZMap.Shop sh : m.shops.values())
                            p.spawnParticle(org.bukkit.Particle.DUST, sh.loc(w).add(0, 1.5, 0), 5, 0.2, 0.2, 0.2, yellow);
                        for (ZMap.Door d : m.doors.values())
                            p.spawnParticle(org.bukkit.Particle.DUST, d.center(w), 8, 0.4, 0.8, 0.4, blue);
                    }
                }.runTaskTimer(plugin, 0L, 20L);
            }
            case "select" -> {
                if (a.length < 2 || plugin.maps().get(a[1]) == null) {
                    Msg.send(p, "<bad>Map nicht gefunden.");
                    return true;
                }
                selected.put(p.getUniqueId(), plugin.maps().get(a[1]).id);
                Msg.send(p, "<ok>Map <txt>" + a[1] + "</txt> gewählt.");
            }
            case "list" -> {
                Msg.send(p, "<txt>Maps:");
                for (ZMap m : plugin.maps().all())
                    p.sendMessage(Msg.mm(" <dim>- <txt>" + m.id + " <mut>(" + m.theme + ", " + m.world + ") "
                            + (m.playable() ? "<ok>spielbar" : "<bad>" + Msg.esc(m.problems()))));
            }
            case "info" -> {
                ZMap m = map(p);
                if (m == null) return true;
                Msg.send(p, "<txt><b>" + Msg.esc(m.display) + "</b> <mut>(" + m.id + ", Thema " + m.theme + ", Welt " + m.world + ")");
                p.sendMessage(Msg.mm(" <mut>Räume: <txt>" + String.join(", ", m.rooms.keySet()) + " <dim>(Start: " + m.startRoom + ")"));
                for (ZMap.Door d : m.doors.values())
                    p.sendMessage(Msg.mm(" <mut>" + d.id + ": <txt>" + d.roomA + " ⇄ " + d.roomB + " <g>" + d.price + " <dim>(" + d.blocks.size() + " Blöcke)"));
                for (ZMap.Window w : m.windows.values())
                    p.sendMessage(Msg.mm(" <mut>" + w.id + ": <txt>Raum " + w.room + " <dim>(" + w.blocks.size() + " Planken)"));
                for (ZMap.Shop s : m.shops.values())
                    p.sendMessage(Msg.mm(" <mut>" + s.id + ": <txt>" + s.type + (s.arg.isEmpty() ? "" : " " + s.arg) + " <g>" + s.price
                            + " <dim>@" + s.x + "," + s.y + "," + s.z));
                p.sendMessage(Msg.mm(m.playable() ? " <ok>✔ spielbar" : " <bad>✘ " + Msg.esc(m.problems())));
            }
            case "setspawn" -> {
                ZMap m = map(p);
                if (m == null) return true;
                m.spawn = Loc.str(p.getLocation());
                m.world = p.getWorld().getName();
                save(p, m);
                Msg.send(p, "<ok>Spawn gesetzt.");
            }
            case "display" -> {
                ZMap m = map(p);
                if (m == null || a.length < 2) return true;
                m.display = String.join(" ", Arrays.copyOfRange(a, 1, a.length));
                save(p, m);
            }
            case "room" -> {
                ZMap m = map(p);
                if (m == null) return true;
                if (a.length < 2) {
                    Msg.send(p, "<mut>/zsetup room <id> [Anzeigename]");
                    return true;
                }
                String name = a.length > 2 ? String.join(" ", Arrays.copyOfRange(a, 2, a.length)) : a[1];
                m.rooms.put(a[1].toLowerCase(), new ZMap.Room(a[1].toLowerCase(), name));
                save(p, m);
                Msg.send(p, "<ok>Raum <txt>" + a[1] + "</txt> = " + Msg.esc(name));
            }
            case "startroom" -> {
                ZMap m = map(p);
                if (m == null || a.length < 2) return true;
                if (!m.rooms.containsKey(a[1].toLowerCase())) {
                    Msg.send(p, "<bad>Raum unbekannt.");
                    return true;
                }
                m.startRoom = a[1].toLowerCase();
                save(p, m);
            }
            case "door" -> {
                ZMap m = map(p);
                if (m == null) return true;
                if (a.length < 4) {
                    Msg.send(p, "<mut>/zsetup door <raumA> <raumB> <preis> <dim>– markierter Bereich = Tür-Blöcke");
                    return true;
                }
                if (!m.rooms.containsKey(a[1].toLowerCase()) || !m.rooms.containsKey(a[2].toLowerCase())) {
                    Msg.send(p, "<bad>Beide Räume müssen existieren (/zsetup room).");
                    return true;
                }
                Vector[] s = sel(p);
                if (s == null) return true;
                ZMap.Door d = new ZMap.Door(m.nextId(m.doors, "door"));
                d.roomA = a[1].toLowerCase();
                d.roomB = a[2].toLowerCase();
                d.price = parse(a[3], 750);
                d.min = s[0];
                d.max = s[1];
                for (Block b : blocks(p.getWorld(), s)) d.blocks.add(ZMap.SavedBlock.of(b));
                if (d.blocks.isEmpty()) {
                    Msg.send(p, "<bad>Im Bereich sind keine Blöcke.");
                    return true;
                }
                m.doors.put(d.id, d);
                save(p, m);
                Msg.send(p, "<ok>Tür <txt>" + d.id + "</txt> (" + d.blocks.size() + " Blöcke, " + d.price + " Gold).");
            }
            case "window" -> {
                ZMap m = map(p);
                if (m == null) return true;
                if (a.length < 2 || !m.rooms.containsKey(a[1].toLowerCase())) {
                    Msg.send(p, "<mut>/zsetup window <raum> <dim>– markierter Bereich = Barrikade; stelle dich DRAUSSEN hin (= Spawn)");
                    return true;
                }
                Vector[] s = sel(p);
                if (s == null) return true;
                List<Block> bl = blocks(p.getWorld(), s);
                if (bl.isEmpty()) {
                    Msg.send(p, "<bad>Im Bereich sind keine Barrikaden-Blöcke.");
                    return true;
                }
                bl.sort(Comparator.comparingInt(Block::getY).reversed());
                ZMap.Window w = new ZMap.Window(m.nextId(m.windows, "win"));
                w.room = a[1].toLowerCase();
                for (Block b : bl) w.blocks.add(ZMap.SavedBlock.of(b));
                Location c = w.center(p.getWorld());
                Location spawn = p.getLocation();
                w.spawn = Loc.str(spawn);
                Vector dir = c.toVector().subtract(spawn.toVector()).setY(0);
                if (dir.lengthSquared() < 0.01) dir = new Vector(1, 0, 0);
                Location inside = c.clone().add(dir.normalize().multiply(2.2));
                inside.setY(spawn.getY());
                w.inside = Loc.str(inside);
                m.windows.put(w.id, w);
                save(p, m);
                Msg.send(p, "<ok>Fenster <txt>" + w.id + "</txt> (" + w.blocks.size() + " Planken). <mut>Innenpunkt geschätzt – ggf. /zsetup windowinside " + w.id);
            }
            case "windowinside" -> {
                ZMap m = map(p);
                if (m == null || a.length < 2 || !m.windows.containsKey(a[1])) {
                    Msg.send(p, "<mut>/zsetup windowinside <fenster-id> <dim>– stelle dich innen vor das Fenster");
                    return true;
                }
                m.windows.get(a[1]).inside = Loc.str(p.getLocation());
                save(p, m);
            }
            case "shop" -> {
                ZMap m = map(p);
                if (m == null) return true;
                if (a.length < 2) {
                    Msg.send(p, "<mut>/zsetup shop <typ> [arg] [preis] <dim>– schaue auf den Shop-Block");
                    p.sendMessage(Msg.mm(" <mut>weapon <waffe> <preis> <dim>(" + String.join(", ", Weapon.all().stream().map(Weapon::id).toList()) + ")"));
                    p.sendMessage(Msg.mm(" <mut>armor <leather|gold|iron|diamond>_<upper|lower> <preis>"));
                    p.sendMessage(Msg.mm(" <mut>perk <perk> <preis> <dim>(" + String.join(", ", Arrays.stream(Perk.values()).map(x -> x.name().toLowerCase()).toList()) + ")"));
                    p.sendMessage(Msg.mm(" <mut>power <dim>(auf einen Hebel schauen)<mut>, ultimate <preis>, team, lucky <preis>"));
                    return true;
                }
                ZMap.ShopType type;
                try {
                    type = ZMap.ShopType.valueOf(a[1].toUpperCase());
                } catch (IllegalArgumentException e) {
                    Msg.send(p, "<bad>Unbekannter Shop-Typ.");
                    return true;
                }
                Block b = p.getTargetBlockExact(6);
                if (b == null) {
                    Msg.send(p, "<bad>Schaue auf einen Block.");
                    return true;
                }
                ZMap.Shop s = new ZMap.Shop(m.nextId(m.shops, "shop"));
                s.type = type;
                boolean needsArg = type == ZMap.ShopType.WEAPON || type == ZMap.ShopType.ARMOR || type == ZMap.ShopType.PERK;
                s.arg = needsArg && a.length > 2 ? a[2].toLowerCase() : "";
                int priceIdx = needsArg ? 3 : 2;
                s.price = a.length > priceIdx ? parse(a[priceIdx], 0) : defaultPrice(type);
                if (type == ZMap.ShopType.WEAPON && Weapon.get(s.arg) == null || type == ZMap.ShopType.PERK && Perk.of(s.arg) == null) {
                    Msg.send(p, "<bad>Unbekannte Waffe/Perk: " + Msg.esc(s.arg));
                    return true;
                }
                s.x = b.getX();
                s.y = b.getY();
                s.z = b.getZ();
                m.shops.put(s.id, s);
                save(p, m);
                Msg.send(p, "<ok>Shop <txt>" + s.id + "</txt>: " + type + " " + s.arg + " <g>" + s.price);
            }
            case "remove" -> {
                ZMap m = map(p);
                if (m == null || a.length < 2) return true;
                String id = a[1];
                boolean ok = m.doors.remove(id) != null || m.windows.remove(id) != null || m.shops.remove(id) != null
                        || m.rooms.remove(id.toLowerCase()) != null;
                if (ok) save(p, m);
                Msg.send(p, ok ? "<ok>Entfernt: " + Msg.esc(id) : "<bad>Nichts mit der ID " + Msg.esc(id));
            }
            case "rounds" -> {
                ZMap m = map(p);
                if (m == null || a.length < 2) return true;
                m.maxRounds = parse(a[1], 0);
                save(p, m);
                Msg.send(p, "<ok>Runden: " + (m.maxRounds == 0 ? "vom Thema" : m.maxRounds));
            }
            case "players" -> {
                ZMap m = map(p);
                if (m == null || a.length < 3) {
                    Msg.send(p, "<mut>/zsetup players <min> <max>");
                    return true;
                }
                m.minPlayers = Math.max(1, parse(a[1], 1));
                m.maxPlayers = Math.max(m.minPlayers, parse(a[2], 4));
                save(p, m);
            }
            case "tp" -> {
                ZMap m = a.length > 1 ? plugin.maps().get(a[1]) : map(p);
                if (m == null || m.spawn() == null) {
                    Msg.send(p, "<bad>Map/Spawn nicht gefunden.");
                    return true;
                }
                if (a.length > 1) selected.put(p.getUniqueId(), m.id);
                p.teleport(m.spawn());
            }
            case "save" -> {
                ZMap m = map(p);
                if (m != null) save(p, m);
            }
            case "delete" -> {
                if (a.length < 3 || !a[2].equalsIgnoreCase("bestätigen")) {
                    Msg.send(p, "<mut>/zsetup delete <map> bestätigen <dim>– löscht nur die Map-Datei, nicht die Welt");
                    return true;
                }
                Msg.send(p, plugin.maps().delete(a[1]) ? "<ok>Map gelöscht." : "<bad>Map nicht gefunden.");
            }
            case "reload" -> {
                plugin.reloadAll();
                Msg.send(p, "<ok>Konfiguration, Gegner, Maps & Partien neu geladen.");
            }
            default -> help(p);
        }
        return true;
    }

    private int defaultPrice(ZMap.ShopType t) {
        return switch (t) {
            case ULTIMATE -> plugin.getConfig().getInt("prices.ultimate", 1500);
            case LUCKY -> plugin.getConfig().getInt("prices.lucky", 1000);
            default -> 0;
        };
    }

    private static int parse(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private String themes() {
        return String.join(", ", plugin.content().themes().stream().map(t -> t.id).toList());
    }

    private static List<Block> blocks(World w, Vector[] s) {
        List<Block> list = new ArrayList<>();
        for (int x = s[0].getBlockX(); x <= s[1].getBlockX(); x++)
            for (int y = s[0].getBlockY(); y <= s[1].getBlockY(); y++)
                for (int z = s[0].getBlockZ(); z <= s[1].getBlockZ(); z++) {
                    Block b = w.getBlockAt(x, y, z);
                    if (!b.getType().isAir()) list.add(b);
                }
        return list;
    }

    private void help(Player p) {
        Msg.send(p, "<txt><b>Map-Einrichtung</b>");
        String[][] h = {
                {"import einkaufszentrum [weltordner]", "fertige Map übernehmen"},
                {"generate <id> <thema>", "Demo-Map automatisch bauen"},
                {"create <id> <thema>", "eigene Map in dieser Welt anlegen"},
                {"select <id> · list · info · tp", "Maps verwalten"},
                {"wand", "Auswahl-Stab (Pos1/Pos2)"},
                {"setspawn · display <name>", "Spawn & Anzeigename"},
                {"room <id> [name] · startroom <id>", "Räume"},
                {"door <raumA> <raumB> <preis>", "Tür aus Auswahl"},
                {"window <raum>", "Fenster aus Auswahl (draußen stehen)"},
                {"shop <typ> [arg] [preis]", "Shop auf angeschauten Block"},
                {"remove <id> · rounds <n> · players <min> <max>", "Sonstiges"},
                {"elevator <id> <raum> [name]", "Aufzug-Haltestelle (Tür anschauen)"},
                {"show", "Spawns, Fenster, Shops & Türen 30 s anzeigen"},
                {"reload", "alles neu laden"},
        };
        for (String[] l : h) p.sendMessage(Msg.mm(" <pri>/zsetup " + Msg.esc(l[0]) + " <dim>– <mut>" + l[1]));
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command c, @NotNull String l, String @NotNull [] a) {
        if (a.length == 1) return filter(SUBS, a[0]);
        String sub = a[0].toLowerCase();
        if (a.length == 2 && sub.equals("import")) return filter(new ArrayList<>(MapImporter.TEMPLATES), a[1]);
        if (a.length == 2 && List.of("select", "tp", "delete").contains(sub))
            return filter(plugin.maps().all().stream().map(m -> m.id).toList(), a[1]);
        if (a.length == 3 && List.of("create", "generate").contains(sub))
            return filter(plugin.content().themes().stream().map((Theme t) -> t.id).toList(), a[2]);
        if (a.length == 2 && sub.equals("shop")) return filter(Arrays.stream(ZMap.ShopType.values()).map(t -> t.name().toLowerCase()).toList(), a[1]);
        if (a.length == 3 && sub.equals("shop")) {
            return switch (a[1].toLowerCase()) {
                case "weapon" -> filter(Weapon.all().stream().map(Weapon::id).toList(), a[2]);
                case "perk" -> filter(Arrays.stream(Perk.values()).map(x -> x.name().toLowerCase()).toList(), a[2]);
                case "armor" -> filter(List.of("leather_upper", "leather_lower", "gold_upper", "gold_lower", "iron_upper", "iron_lower",
                        "diamond_upper", "diamond_lower"), a[2]);
                default -> List.of();
            };
        }
        if (s instanceof Player p && List.of("door", "window", "room", "startroom").contains(sub)) {
            ZMap m = plugin.maps().get(selected.get(p.getUniqueId()));
            if (m != null && (a.length == 2 || sub.equals("door") && a.length == 3)) return filter(new ArrayList<>(m.rooms.keySet()), a[a.length - 1]);
        }
        if (s instanceof Player p && List.of("remove", "windowinside").contains(sub) && a.length == 2) {
            ZMap m = plugin.maps().get(selected.get(p.getUniqueId()));
            if (m != null) {
                List<String> ids = new ArrayList<>(m.windows.keySet());
                if (sub.equals("remove")) {
                    ids.addAll(m.doors.keySet());
                    ids.addAll(m.shops.keySet());
                    ids.addAll(m.rooms.keySet());
                }
                return filter(ids, a[1]);
            }
        }
        return List.of();
    }

    private static List<String> filter(List<String> list, String prefix) {
        return list.stream().filter(x -> x.toLowerCase().startsWith(prefix.toLowerCase())).toList();
    }

    @EventHandler
    public void onWand(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getClickedBlock() == null) return;
        if (!"wand".equals(Items.tag(e.getItem())) || !e.getPlayer().hasPermission("zombies.admin")) return;
        e.setCancelled(true);
        Vector v = e.getClickedBlock().getLocation().toVector();
        Vector[] s = selection.computeIfAbsent(e.getPlayer().getUniqueId(), k -> new Vector[2]);
        int i = e.getAction() == Action.LEFT_CLICK_BLOCK ? 0 : 1;
        s[i] = v;
        Msg.send(e.getPlayer(), "<acc>Pos" + (i + 1) + " <mut>= " + Loc.vec(v));
    }
}
