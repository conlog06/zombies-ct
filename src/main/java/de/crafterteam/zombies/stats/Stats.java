package de.crafterteam.zombies.stats;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.game.ZPlayer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

/** Dauerhafte Statistiken (plugins/Zombies/stats.yml) – zusätzlich gehen sie an das LobbySystem. */
public final class Stats {

    public static final class Entry {
        public String name = "?";
        public int games, wins, kills, downs, revives, deaths, bestRound, rounds, headshots;
        public long gold;
    }

    private final ZombiesPlugin plugin;
    private final File file;
    private YamlConfiguration yaml;

    public Stats(ZombiesPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "stats.yml");
        yaml = YamlConfiguration.loadConfiguration(file);
    }

    public Entry get(UUID id) {
        Entry e = new Entry();
        ConfigurationSection c = yaml.getConfigurationSection(id.toString());
        if (c == null) return e;
        e.name = c.getString("name", "?");
        e.games = c.getInt("games");
        e.wins = c.getInt("wins");
        e.kills = c.getInt("kills");
        e.downs = c.getInt("downs");
        e.revives = c.getInt("revives");
        e.deaths = c.getInt("deaths");
        e.bestRound = c.getInt("best-round");
        e.rounds = c.getInt("rounds");
        e.headshots = c.getInt("headshots");
        e.gold = c.getLong("gold");
        return e;
    }

    /** Beste Spieler: höchste Runde, dann Siege, dann Kills. */
    public java.util.List<Entry> top(int n) {
        java.util.List<Entry> all = new java.util.ArrayList<>();
        for (String k : yaml.getKeys(false)) {
            try {
                all.add(get(UUID.fromString(k)));
            } catch (IllegalArgumentException ignored) {
            }
        }
        all.sort((a, b) -> a.bestRound != b.bestRound ? b.bestRound - a.bestRound : a.wins != b.wins ? b.wins - a.wins : b.kills - a.kills);
        return all.subList(0, Math.min(n, all.size()));
    }

    public UUID byName(String name) {
        for (String k : yaml.getKeys(false)) if (name.equalsIgnoreCase(yaml.getString(k + ".name"))) return UUID.fromString(k);
        return null;
    }

    /** Am Ende (oder beim Verlassen) einer Partie. finished = Partie regulär beendet. */
    public void record(ZPlayer z, int round, boolean win, boolean finished) {
        if (z.recorded) return;
        z.recorded = true;
        Entry e = get(z.id);
        String p = z.id + ".";
        yaml.set(p + "name", z.name);
        yaml.set(p + "games", e.games + 1);
        yaml.set(p + "wins", e.wins + (win ? 1 : 0));
        yaml.set(p + "kills", e.kills + z.kills);
        yaml.set(p + "downs", e.downs + z.downs);
        yaml.set(p + "revives", e.revives + z.revives);
        yaml.set(p + "deaths", e.deaths + z.deaths);
        yaml.set(p + "best-round", Math.max(e.bestRound, round));
        yaml.set(p + "rounds", e.rounds + round);
        yaml.set(p + "headshots", e.headshots + z.headshots);
        yaml.set(p + "gold", e.gold + z.goldTotal);
    }

    public void saveAsync() {
        String data = yaml.saveToString();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                java.nio.file.Files.writeString(file.toPath(), data);
            } catch (IOException ex) {
                plugin.getLogger().warning("stats.yml konnte nicht gespeichert werden: " + ex.getMessage());
            }
        });
    }

    public void save() {
        try {
            yaml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("stats.yml konnte nicht gespeichert werden: " + ex.getMessage());
        }
    }
}
