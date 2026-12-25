package de.crafterteam.zombies.map;

import de.crafterteam.zombies.util.Loc;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Eine Zombies-Map: Räume, Türen (kaufbar), Fenster (Gegner-Eingänge mit Barrikaden) und Shops.
 * Blöcke von Türen/Barrikaden werden beim Einrichten gespeichert und nach jeder Runde wiederhergestellt.
 */
public final class ZMap {

    public final String id;
    public String display, theme, world;
    /** Kopie einer anderen Map (mehrere Partien pro Map) – Rekorde laufen auf der Original-ID. */
    public String instanceOf;

    public String recordId() {
        return instanceOf != null ? instanceOf : id;
    }
    public String spawn;
    public String startRoom = "start";
    public int maxRounds = 0;              // 0 = vom Thema
    public int minPlayers = 2, maxPlayers = 4;
    public final Map<String, Room> rooms = new LinkedHashMap<>();
    public final Map<String, Door> doors = new LinkedHashMap<>();
    public final Map<String, Window> windows = new LinkedHashMap<>();
    public final Map<String, Shop> shops = new LinkedHashMap<>();
    public final Map<String, Elevator> elevators = new LinkedHashMap<>();
    /** Aus einer Vorlage im Jar importiert (für automatische Updates). */
    public String template;
    public int templateVersion;

    public ZMap(String id) {
        this.id = id;
        this.display = id;
    }

    // ── Bestandteile ─────────────────────────────────────────────────

    public static final class Room {
        public final String id;
        public String name;

        public Room(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /** Gespeicherter Block (Position + Daten) zum Wiederherstellen. */
    public record SavedBlock(int x, int y, int z, String data) {
        public Block block(World w) {
            return w.getBlockAt(x, y, z);
        }

        public static SavedBlock of(Block b) {
            return new SavedBlock(b.getX(), b.getY(), b.getZ(), b.getBlockData().getAsString());
        }

        public String str() {
            return x + "," + y + "," + z + ";" + data;
        }

        public static SavedBlock parse(String s) {
            int i = s.indexOf(';');
            Vector v = Loc.parseVec(s.substring(0, i));
            return new SavedBlock(v.getBlockX(), v.getBlockY(), v.getBlockZ(), s.substring(i + 1));
        }

        public void restore(World w) {
            try {
                BlockData d = Bukkit.createBlockData(data);
                block(w).setBlockData(d, false);
            } catch (IllegalArgumentException e) {
                block(w).setType(Material.STONE, false);
            }
        }
    }

    public static final class Door {
        public final String id;
        public int price;
        public String roomA, roomB;
        public Vector min, max;
        public final List<SavedBlock> blocks = new ArrayList<>();

        public Door(String id) {
            this.id = id;
        }

        public boolean contains(Block b) {
            return b.getX() >= min.getBlockX() - 1 && b.getX() <= max.getBlockX() + 1
                    && b.getY() >= min.getBlockY() - 1 && b.getY() <= max.getBlockY() + 1
                    && b.getZ() >= min.getBlockZ() - 1 && b.getZ() <= max.getBlockZ() + 1;
        }

        public Location center(World w) {
            return Loc.center(w, min, max);
        }
    }

    public static final class Window {
        public final String id;
        public String room;
        public String spawn, inside;
        /** Barrikaden-Blöcke, von oben nach unten – jede Stufe ein Block. */
        public final List<SavedBlock> blocks = new ArrayList<>();

        public Window(String id) {
            this.id = id;
        }

        public Location center(World w) {
            double x = 0, y = 0, z = 0;
            for (SavedBlock b : blocks) {
                x += b.x + 0.5;
                y += b.y;
                z += b.z + 0.5;
            }
            int n = Math.max(1, blocks.size());
            return new Location(w, x / n, y / n, z / n);
        }
    }

    public enum ShopType {
        WEAPON, ARMOR, PERK, POWER, ULTIMATE, TEAM, LUCKY, UPGRADE, TRAP
    }

    public static final class Shop {
        public final String id;
        public ShopType type;
        public String arg = "";
        public int price;
        public int x, y, z;
        /** Shop in einem Itemrahmen: Blickrichtung des Rahmens (weg von der Wand). */
        public boolean frame;
        public int fx, fz;
        /** Zweiter Block (z. B. andere Hälfte einer Doppeltruhe) – null = keiner. */
        public Vector pair;
        /** Raum, in dem der Shop steht (für Meldungen / Glückskisten-Umzug), optional. */
        public String room;

        public Shop(String id) {
            this.id = id;
        }

        public boolean is(Block b) {
            if (b.getX() == x && b.getZ() == z && Math.abs(b.getY() - y) <= 1) return true;
            if (pair != null && b.getX() == pair.getBlockX() && b.getZ() == pair.getBlockZ() && Math.abs(b.getY() - pair.getBlockY()) <= 1) return true;
            // Rahmen-Shop: auch die Wand dahinter anklickbar
            return frame && b.getX() == x - fx && b.getZ() == z - fz && b.getY() == y;
        }

        public Location loc(World w) {
            return new Location(w, x + 0.5, y, z + 0.5);
        }
    }

    /** Aufzug: mehrere Haltestellen (Tür + Standpunkt) auf verschiedenen Etagen. */
    public static final class Elevator {
        public final String id;
        public String name;
        public final java.util.List<Stop> stops = new ArrayList<>();

        public Elevator(String id) {
            this.id = id;
        }
    }

    public static final class Stop {
        public String room, name, stand;
        public Vector door;

        public boolean isDoor(Block b) {
            return b.getX() == door.getBlockX() && b.getZ() == door.getBlockZ() && b.getY() >= door.getBlockY() - 1 && b.getY() <= door.getBlockY() + 2;
        }
    }

    // ── Hilfen ───────────────────────────────────────────────────────

    public World bukkitWorld() {
        return de.crafterteam.zombies.util.Worlds.find(world);
    }

    public Location spawn() {
        World w = bukkitWorld();
        return w == null ? null : Loc.parse(w, spawn);
    }

    public boolean playable() {
        return bukkitWorld() != null && spawn != null && !windows.isEmpty() && rooms.containsKey(startRoom);
    }

    public String problems() {
        List<String> p = new ArrayList<>();
        if (bukkitWorld() == null) p.add("Welt '" + world + "' nicht geladen");
        if (spawn == null) p.add("kein Spawn (/zsetup setspawn)");
        if (!rooms.containsKey(startRoom)) p.add("Startraum '" + startRoom + "' fehlt (/zsetup room)");
        if (windows.isEmpty()) p.add("keine Fenster (/zsetup window)");
        return String.join(", ", p);
    }

    public String nextId(Map<String, ?> map, String prefix) {
        int i = 1;
        while (map.containsKey(prefix + i)) i++;
        return prefix + i;
    }

    public Shop shopAt(Block b) {
        return shops.values().stream().filter(s -> s.is(b)).min(Comparator.comparingInt(s -> Math.abs(s.y - b.getY()))).orElse(null);
    }

    public Door doorAt(Block b) {
        for (Door d : doors.values()) if (d.contains(b)) return d;
        return null;
    }

    // ── Laden / Speichern ────────────────────────────────────────────

    public static ZMap load(File file) {
        return load(file, file.getName().replace(".yml", ""));
    }

    /** Laden unter anderer ID (z. B. weitere Partie derselben Map). */
    public static ZMap load(File file, String id) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ZMap m = new ZMap(id);
        m.display = y.getString("display", m.id);
        m.theme = y.getString("theme", "totenstadt");
        m.world = y.getString("world", "world");
        m.spawn = y.getString("spawn");
        m.startRoom = y.getString("start-room", "start");
        m.maxRounds = y.getInt("max-rounds", 0);
        m.minPlayers = y.getInt("min-players", 2);
        m.maxPlayers = y.getInt("max-players", 4);
        ConfigurationSection rs = y.getConfigurationSection("rooms");
        if (rs != null) for (String k : rs.getKeys(false)) m.rooms.put(k, new Room(k, rs.getString(k, k)));
        ConfigurationSection ds = y.getConfigurationSection("doors");
        if (ds != null) for (String k : ds.getKeys(false)) {
            ConfigurationSection c = ds.getConfigurationSection(k);
            Door d = new Door(k);
            d.price = c.getInt("price", 750);
            d.roomA = c.getString("room-a");
            d.roomB = c.getString("room-b");
            d.min = Loc.parseVec(c.getString("min"));
            d.max = Loc.parseVec(c.getString("max"));
            for (String s : c.getStringList("blocks")) d.blocks.add(SavedBlock.parse(s));
            m.doors.put(k, d);
        }
        ConfigurationSection ws = y.getConfigurationSection("windows");
        if (ws != null) for (String k : ws.getKeys(false)) {
            ConfigurationSection c = ws.getConfigurationSection(k);
            Window w = new Window(k);
            w.room = c.getString("room", m.startRoom);
            w.spawn = c.getString("spawn");
            w.inside = c.getString("inside");
            for (String s : c.getStringList("blocks")) w.blocks.add(SavedBlock.parse(s));
            m.windows.put(k, w);
        }
        ConfigurationSection ss = y.getConfigurationSection("shops");
        if (ss != null) for (String k : ss.getKeys(false)) {
            ConfigurationSection c = ss.getConfigurationSection(k);
            Shop s = new Shop(k);
            try {
                s.type = ShopType.valueOf(c.getString("type", "WEAPON").toUpperCase());
            } catch (IllegalArgumentException e) {
                continue;
            }
            s.arg = c.getString("arg", "");
            s.price = c.getInt("price", 0);
            Vector v = Loc.parseVec(c.getString("block"));
            s.x = v.getBlockX();
            s.y = v.getBlockY();
            s.z = v.getBlockZ();
            readFrame(s, c.getString("frame"));
            readExtra(s, c);
            m.shops.put(k, s);
        }
        readElevators(m, y.getConfigurationSection("elevators"));
        m.template = y.getString("template");
        m.templateVersion = y.getInt("template-version", 0);
        return m;
    }

    public static void readExtra(Shop s, ConfigurationSection c) {
        String pr = c.getString("pair");
        if (pr != null && !pr.isBlank()) s.pair = Loc.parseVec(pr);
        s.room = c.getString("room");
    }

    public static void readFrame(Shop s, String f) {
        if (f == null || f.isBlank()) return;
        String[] p = f.split(",");
        s.frame = true;
        s.fx = Integer.parseInt(p[0].trim());
        s.fz = Integer.parseInt(p[1].trim());
    }

    public static void readElevators(ZMap m, ConfigurationSection es) {
        if (es == null) return;
        for (String k : es.getKeys(false)) {
            ConfigurationSection c = es.getConfigurationSection(k);
            Elevator e = new Elevator(k);
            e.name = c.getString("name", "Aufzug");
            for (Map<?, ?> raw : c.getMapList("stops")) {
                Stop st = new Stop();
                st.room = String.valueOf(raw.get("room"));
                st.name = String.valueOf(raw.containsKey("name") ? raw.get("name") : st.room);
                st.stand = String.valueOf(raw.get("stand"));
                st.door = Loc.parseVec(String.valueOf(raw.get("door")));
                e.stops.add(st);
            }
            if (e.stops.size() >= 2) m.elevators.put(k, e);
        }
    }

    public void save(File file) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.set("display", display);
        y.set("theme", theme);
        y.set("world", world);
        y.set("spawn", spawn);
        y.set("start-room", startRoom);
        y.set("max-rounds", maxRounds);
        y.set("min-players", minPlayers);
        y.set("max-players", maxPlayers);
        for (Room r : rooms.values()) y.set("rooms." + r.id, r.name);
        for (Door d : doors.values()) {
            String p = "doors." + d.id + ".";
            y.set(p + "price", d.price);
            y.set(p + "room-a", d.roomA);
            y.set(p + "room-b", d.roomB);
            y.set(p + "min", Loc.vec(d.min));
            y.set(p + "max", Loc.vec(d.max));
            y.set(p + "blocks", d.blocks.stream().map(SavedBlock::str).toList());
        }
        for (Window w : windows.values()) {
            String p = "windows." + w.id + ".";
            y.set(p + "room", w.room);
            y.set(p + "spawn", w.spawn);
            y.set(p + "inside", w.inside);
            y.set(p + "blocks", w.blocks.stream().map(SavedBlock::str).toList());
        }
        for (Shop s : shops.values()) {
            String p = "shops." + s.id + ".";
            y.set(p + "type", s.type.name());
            y.set(p + "arg", s.arg);
            y.set(p + "price", s.price);
            y.set(p + "block", s.x + "," + s.y + "," + s.z);
            if (s.frame) y.set(p + "frame", s.fx + "," + s.fz);
            if (s.pair != null) y.set(p + "pair", s.pair.getBlockX() + "," + s.pair.getBlockY() + "," + s.pair.getBlockZ());
            if (s.room != null) y.set(p + "room", s.room);
        }
        for (Elevator e : elevators.values()) {
            y.set("elevators." + e.id + ".name", e.name);
            java.util.List<Map<String, Object>> list = new ArrayList<>();
            for (Stop st : e.stops) {
                Map<String, Object> mm = new LinkedHashMap<>();
                mm.put("room", st.room);
                mm.put("name", st.name);
                mm.put("door", Loc.vec(st.door));
                mm.put("stand", st.stand);
                list.add(mm);
            }
            y.set("elevators." + e.id + ".stops", list);
        }
        if (template != null) {
            y.set("template", template);
            y.set("template-version", templateVersion);
        }
        y.save(file);
    }
}
