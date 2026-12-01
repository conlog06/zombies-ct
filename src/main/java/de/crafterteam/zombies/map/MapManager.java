package de.crafterteam.zombies.map;

import de.crafterteam.zombies.ZombiesPlugin;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Maps in plugins/Zombies/maps/&lt;id&gt;.yml */
public final class MapManager {

    private final ZombiesPlugin plugin;
    private final File dir;
    private final Map<String, ZMap> maps = new LinkedHashMap<>();

    public MapManager(ZombiesPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "maps");
    }

    public void load() {
        maps.clear();
        if (!dir.isDirectory() && !dir.mkdirs()) return;
        File[] files = dir.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) return;
        for (File f : files) {
            try {
                ZMap m = ZMap.load(f);
                maps.put(m.id.toLowerCase(), m);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Map " + f.getName() + " konnte nicht geladen werden: " + e.getMessage());
            }
        }
    }

    public Collection<ZMap> all() {
        return maps.values();
    }

    public ZMap get(String id) {
        return id == null ? null : maps.get(id.toLowerCase());
    }

    public void add(ZMap m) {
        maps.put(m.id.toLowerCase(), m);
    }

    public boolean save(ZMap m) {
        try {
            dir.mkdirs();
            m.save(new File(dir, m.id + ".yml"));
            return true;
        } catch (IOException e) {
            plugin.getLogger().warning("Map " + m.id + " konnte nicht gespeichert werden: " + e.getMessage());
            return false;
        }
    }

    public boolean delete(String id) {
        ZMap m = maps.remove(id.toLowerCase());
        return m != null && new File(dir, m.id + ".yml").delete();
    }
}
