package de.crafterteam.zombies.content;

import de.crafterteam.zombies.ZombiesPlugin;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Lädt Gegner-Typen und Map-Themen aus plugins/Zombies/mobs.yml (Standard: aus dem Jar). */
public final class Content {

    private final ZombiesPlugin plugin;
    private final Map<String, MobType> mobs = new LinkedHashMap<>();
    private final Map<String, Theme> themes = new LinkedHashMap<>();

    public Content(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        File f = new File(plugin.getDataFolder(), "mobs.yml");
        if (!f.exists()) plugin.saveResource("mobs.yml", false);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        // Neue Standard-Version im Plugin (z. B. Gegner ersetzt) → alte Datei sichern und ersetzen
        var def = plugin.getResource("mobs.yml");
        if (def != null) {
            int jarVersion = YamlConfiguration.loadConfiguration(new InputStreamReader(def, StandardCharsets.UTF_8)).getInt("version", 0);
            int fileVersion = y.getInt("version", 0);
            if (jarVersion > fileVersion && plugin.getConfig().getBoolean("mobs-auto-update", true)) {
                File backup = new File(plugin.getDataFolder(), "mobs-alt-" + fileVersion + ".yml");
                if (f.renameTo(backup) || f.delete()) {
                    plugin.saveResource("mobs.yml", true);
                    y = YamlConfiguration.loadConfiguration(f);
                    plugin.getLogger().info("mobs.yml auf Version " + jarVersion + " aktualisiert (alte Datei: " + backup.getName() + ").");
                }
            }
        }
        // fehlende Einträge aus der Standard-Datei ergänzen (neue Gegner nach Updates)
        var in = plugin.getResource("mobs.yml");
        if (in != null) y.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
        mobs.clear();
        themes.clear();
        ConfigurationSection ms = y.getConfigurationSection("mobs");
        if (ms != null) for (String id : ms.getKeys(false)) mobs.put(id.toLowerCase(), new MobType(id.toLowerCase(), ms.getConfigurationSection(id)));
        ConfigurationSection ts = y.getConfigurationSection("themes");
        if (ts != null) for (String id : ts.getKeys(false)) themes.put(id.toLowerCase(), new Theme(id.toLowerCase(), ts.getConfigurationSection(id)));
        plugin.getLogger().info(mobs.size() + " Gegner-Typen, " + themes.size() + " Themen geladen.");
    }

    public MobType mob(String id) {
        return id == null ? null : mobs.get(id.toLowerCase());
    }

    public Map<String, MobType> mobs() {
        return mobs;
    }

    public Theme theme(String id) {
        return id == null ? null : themes.get(id.toLowerCase());
    }

    public Collection<Theme> themes() {
        return themes.values();
    }
}
