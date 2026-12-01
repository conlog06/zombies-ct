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
