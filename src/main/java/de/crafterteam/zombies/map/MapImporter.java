package de.crafterteam.zombies.map;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.util.Loc;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Vector;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Fertige Maps aus dem Jar (src/main/resources/templates/&lt;id&gt;.yml) in eine geladene Welt übernehmen:
 * Bau-Änderungen anwenden (Türen schließen, Hilfs-Schilder entfernen, Shop-Sockel setzen),
 * danach Türen/Fenster aus den echten Blöcken der Welt speichern.
 */
public final class MapImporter {

    public static final Set<String> TEMPLATES = Set.of("einkaufszentrum", "sackgasse");

    private MapImporter() {
    }

    /** Ziel-Weltordner einer Vorlage (Einkaufszentrum: config import.world-folder). */
    public static String folder(ZombiesPlugin plugin, String id, YamlConfiguration tpl) {
        if (id.equals("einkaufszentrum")) return plugin.getConfig().getString("import.world-folder", "Zombies");
        String key = "import.folders." + id;
        if (plugin.getConfig().isString(key)) return plugin.getConfig().getString(key);
        return tpl.getString("folder", id);
    }

    public static List<String> aliases(String id, YamlConfiguration tpl) {
        List<String> a = new ArrayList<>(tpl.getStringList("folder-aliases"));
        if (id.equals("einkaufszentrum")) a.addAll(List.of("Zombies_Map_NecroAestasia", "Zombies_Map_NecroAestasia-main"));
        return a;
    }

    /** Ergebnis eines Imports – message für Spieler/Konsole (MiniMessage). */
    public record Result(ZMap map, String message) {
    }

    /**
     * Vorlage in eine Welt importieren: Ordner finden (auch unter anderem Namen oder in world/dimensions),
     * laden/konvertieren, Bau-Änderungen anwenden, Map speichern.
     */
    public static Result importTemplate(ZombiesPlugin plugin, String id, String worldName, boolean force) {
        YamlConfiguration tpl = template(plugin, id);
        if (tpl == null) return new Result(null, "<bad>Vorlage " + id + " fehlt im Plugin.");
        if (worldName == null || worldName.isBlank()) worldName = folder(plugin, id, tpl);
        StringBuilder info = new StringBuilder();
        World w = de.crafterteam.zombies.util.Worlds.find(worldName);
        if (w == null) {
            try {
                String moved = de.crafterteam.zombies.util.Worlds.rescue(worldName, aliases(id, tpl).toArray(new String[0]));
                if (moved != null && !moved.isEmpty()) info.append("<mut>").append(moved).append(". ");
            } catch (java.io.IOException ex) {
                return new Result(null, "<bad>Ordner konnte nicht verschoben werden: " + ex.getMessage());
            }
            if (!de.crafterteam.zombies.util.Worlds.exists(worldName))
                return new Result(null, "<bad>Weltordner <txt>" + worldName + "</txt> nicht gefunden. <mut>Lege den Ordner (mit level.dat und region/) in den Server-Ordner.");
            w = de.crafterteam.zombies.util.Worlds.load(worldName);
            if (w == null) return new Result(null, "<bad>Welt " + worldName + " konnte nicht geladen werden – siehe Konsole.");
        }
        if (plugin.maps().get(id) != null && !force)
            return new Result(plugin.maps().get(id), "<bad>Map " + id + " ist schon eingerichtet. <mut>Neu importieren: /zsetup import " + id + " " + worldName + " neu");
        int edits = applyEdits(w, tpl.getStringList("edits"));
        ZMap m = build(id, tpl, w);
        w.save();
        plugin.maps().add(m);
        plugin.maps().save(m);
        return new Result(m, info + "<ok>Map <txt>" + m.display + "</txt> importiert: " + m.rooms.size() + " Räume, " + m.doors.size() + " Türen, "
                + m.windows.size() + " Fenster, " + m.shops.size() + " Shops <dim>(" + edits + " Bau-Änderungen)");
    }

    /** Beim Start: Vorlagen, deren Weltordner im Server liegt, aber noch nicht eingerichtet sind, automatisch importieren. */
    public static void autoImport(ZombiesPlugin plugin) {
        if (!plugin.getConfig().getBoolean("import.auto", true)) return;
        for (String id : TEMPLATES) {
            if (plugin.maps().get(id) != null) continue;
            boolean known = false;
            for (ZMap m : plugin.maps().all()) known |= id.equals(m.template);
            if (known) continue;
            YamlConfiguration tpl = template(plugin, id);
            if (tpl == null) continue;
            String target = folder(plugin, id, tpl);
            boolean found = de.crafterteam.zombies.util.Worlds.exists(target);
            for (String a : aliases(id, tpl)) found |= de.crafterteam.zombies.util.Worlds.exists(a);
            if (!found) continue;
            plugin.getLogger().info("Neue Map gefunden – importiere Vorlage " + id + " …");
            Result r = importTemplate(plugin, id, target, false);
            plugin.getLogger().info(de.crafterteam.zombies.util.Msg.plain(de.crafterteam.zombies.util.Msg.mm(r.message())));
        }
    }

    public static YamlConfiguration template(ZombiesPlugin plugin, String id) {
        InputStream in = plugin.getResource("templates/" + id.toLowerCase() + ".yml");
        return in == null ? null : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    /**
     * Automatisches Update einer importierten Map, wenn das Plugin eine neuere Vorlage mitbringt
     * (neue Shops, Aufzüge, Bau-Korrekturen). @return neue Map oder null
     */
    public static ZMap upgrade(ZombiesPlugin plugin, ZMap old) {
        String id = old.template != null ? old.template : (TEMPLATES.contains(old.id) ? old.id : null);
        if (id == null) return null;
        YamlConfiguration tpl = template(plugin, id);
        World w = old.bukkitWorld();
        if (tpl == null || w == null || tpl.getInt("template-version", 1) <= old.templateVersion) return null;
        if (old.templateVersion == 0 && old.template == null && tpl.getInt("template-version", 1) <= 1) return null;
        int n = applyEdits(w, tpl.getStringList("edits"));
        ZMap m = build(old.id, tpl, w, old);
        plugin.getLogger().info("Map " + old.id + " auf Vorlage v" + m.templateVersion + " aktualisiert (" + n + " Bau-Änderungen, "
                + m.shops.size() + " Shops, " + m.elevators.size() + " Aufzüge).");
        return m;
    }

    /** @return Anzahl angewendeter Block-Änderungen */
    public static int applyEdits(World w, List<String> edits) {
        int n = 0;
        for (String e : edits) {
            String[] p = e.split(" ", 3);
            try {
                Vector v = Loc.parseVec(p[1]);
                Block target = w.getBlockAt(v.getBlockX(), v.getBlockY(), v.getBlockZ());
                if (p[0].equals("copy")) {
                    Vector s = Loc.parseVec(p[2]);
                    target.setBlockData(w.getBlockAt(s.getBlockX(), s.getBlockY(), s.getBlockZ()).getBlockData(), false);
                } else if (p[0].equals("set")) {
                    target.setBlockData(Bukkit.createBlockData(p[2]), false);
                }
                n++;
            } catch (RuntimeException ex) {
                Bukkit.getLogger().warning("[Zombies] Import-Änderung übersprungen: " + e + " (" + ex.getMessage() + ")");
            }
        }
        return n;
    }

    public static ZMap build(String id, YamlConfiguration y, World w) {
        return build(id, y, w, null);
    }

    /** old = bisherige Map (Tür-/Fensterblöcke werden von dort übernommen, falls gerade offen/kaputt). */
    public static ZMap build(String id, YamlConfiguration y, World w, ZMap old) {
        ZMap m = new ZMap(id);
        m.template = id;
        m.templateVersion = y.getInt("template-version", 1);
        m.world = w.getName();
        m.display = y.getString("display", id);
        m.theme = y.getString("theme", "totenstadt");
        m.startRoom = y.getString("start-room", "start");
        m.maxRounds = y.getInt("max-rounds", 0);
        m.minPlayers = y.getInt("min-players", 2);
        m.maxPlayers = y.getInt("max-players", 4);
        m.spawn = y.getString("spawn");
        ConfigurationSection rs = y.getConfigurationSection("rooms");
        if (rs != null) for (String k : rs.getKeys(false)) m.rooms.put(k, new ZMap.Room(k, rs.getString(k)));
        ConfigurationSection ds = y.getConfigurationSection("doors");
        if (ds != null) for (String k : ds.getKeys(false)) {
            ConfigurationSection c = ds.getConfigurationSection(k);
            ZMap.Door d = new ZMap.Door(k);
            d.price = c.getInt("price", 750);
            d.roomA = c.getString("room-a");
            d.roomB = c.getString("room-b");
            d.min = Loc.parseVec(c.getString("min"));
            d.max = Loc.parseVec(c.getString("max"));
            ZMap.Door od = old == null ? null : old.doors.get(k);
            if (od != null && !od.blocks.isEmpty()) d.blocks.addAll(od.blocks);
            else for (String s : c.getStringList("cells")) {
                Vector v = Loc.parseVec(s);
                Block b = w.getBlockAt(v.getBlockX(), v.getBlockY(), v.getBlockZ());
                if (!b.getType().isAir()) d.blocks.add(ZMap.SavedBlock.of(b));
            }
            m.doors.put(k, d);
        }
        ConfigurationSection ws = y.getConfigurationSection("windows");
        if (ws != null) for (String k : ws.getKeys(false)) {
            ConfigurationSection c = ws.getConfigurationSection(k);
            ZMap.Window win = new ZMap.Window(k);
            win.room = c.getString("room");
            win.spawn = c.getString("spawn");
            win.inside = c.getString("inside");
            ZMap.Window ow = old == null ? null : old.windows.get(k);
            if (ow != null && ow.blocks.size() >= c.getStringList("cells").size()) {
                win.blocks.addAll(ow.blocks);
                m.windows.put(k, win);
                continue;
            }
            List<Block> blocks = new ArrayList<>();
            for (String s : c.getStringList("cells")) {
                Vector v = Loc.parseVec(s);
                Block b = w.getBlockAt(v.getBlockX(), v.getBlockY(), v.getBlockZ());
                if (!b.getType().isAir()) blocks.add(b);
            }
            blocks.sort((a, b) -> Integer.compare(b.getY(), a.getY()));
            for (Block b : blocks) win.blocks.add(ZMap.SavedBlock.of(b));
            m.windows.put(k, win);
        }
        ConfigurationSection ss = y.getConfigurationSection("shops");
        if (ss != null) for (String k : ss.getKeys(false)) {
            ConfigurationSection c = ss.getConfigurationSection(k);
            ZMap.Shop s = new ZMap.Shop(k);
            s.type = ZMap.ShopType.valueOf(c.getString("type", "WEAPON"));
            s.arg = c.getString("arg", "");
            s.price = c.getInt("price", 0);
            Vector v = Loc.parseVec(c.getString("block"));
            s.x = v.getBlockX();
            s.y = v.getBlockY();
            s.z = v.getBlockZ();
            ZMap.readFrame(s, c.getString("frame"));
            ZMap.readExtra(s, c);
            m.shops.put(k, s);
        }
        ZMap.readElevators(m, y.getConfigurationSection("elevators"));
        if (old != null) {
            m.minPlayers = old.minPlayers;
            m.maxPlayers = old.maxPlayers;
            m.maxRounds = old.maxRounds;
        }
        Location sp = m.spawn();
        if (sp != null) w.setSpawnLocation(sp);
        return m;
    }
}
