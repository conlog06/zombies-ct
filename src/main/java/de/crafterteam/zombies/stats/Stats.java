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
        public int games, wins, kills, downs, revives, deaths, bestRound, rounds, headshots, bestKills, mvps;
        public long gold, damage;
        // Solo-Übung (eigene Statistik)
        public int soloGames, soloBestRound, soloKills, soloHeadshots;
        public long xp;

        public int level() {
            return Stats.level(xp);
        }
    }

    // ── Level (XP) ───────────────────────────────────────────────────

    /** XP, die für den Schritt von Level l auf l+1 nötig sind. */
    public static long need(int l) {
        return 100 + 60L * (l - 1);
    }

    public static int level(long xp) {
        int l = 1;
        while (xp >= need(l) && l < 500) {
            xp -= need(l);
            l++;
        }
        return l;
    }

    /** XP innerhalb des aktuellen Levels. */
    public static long progress(long xp) {
        int l = 1;
        while (xp >= need(l) && l < 500) {
            xp -= need(l);
            l++;
        }
        return xp;
    }

    /** XP gutschreiben. @return Anzahl neuer Level */
    public int addXp(UUID id, String name, long amount) {
        long before = yaml.getLong(id + ".xp");
        yaml.set(id + ".name", name);
        yaml.set(id + ".xp", before + amount);
        levelCache.put(id, level(before + amount));
        return level(before + amount) - level(before);
    }

    private final java.util.Map<UUID, Integer> levelCache = new java.util.concurrent.ConcurrentHashMap<>();

    /** Level (gecacht – für Tab/Anzeigen). */
    public int level(UUID id) {
        return levelCache.computeIfAbsent(id, k -> level(yaml.getLong(k + ".xp")));
    }

    // ── Map-Rekorde (Speedrun) ───────────────────────────────────────

    private File recordFile;
    private YamlConfiguration records;

    private YamlConfiguration records() {
        if (records == null) {
            recordFile = new File(plugin.getDataFolder(), "records.yml");
            records = YamlConfiguration.loadConfiguration(recordFile);
        }
        return records;
    }

    /** Bestzeit (Sekunden) bis Runde r auf einer Map, 0 = keine. */
    public long recordTime(String map, int r) {
        return records().getLong(map + ".r" + r + ".time");
    }

    public String recordTeam(String map, int r) {
        return records().getString(map + ".r" + r + ".team", "?");
    }

    /** Höchstwert-Rekord (z. B. Wochen-Challenge: beste Runde) – gespeichert im Feld time. */
    public void tryRecordMax(String key, long value, String team) {
        records().set(key + ".r0.time", value);
        records().set(key + ".r0.team", team);
        String data = records().saveToString();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                java.nio.file.Files.writeString(recordFile.toPath(), data);
            } catch (IOException ex) {
                plugin.getLogger().warning("records.yml: " + ex.getMessage());
            }
        });
    }

    /** @return true = neuer Rekord */
    public boolean tryRecord(String map, int r, long secs, String team) {
        long old = recordTime(map, r);
        if (old > 0 && old <= secs) return false;
        records().set(map + ".r" + r + ".time", secs);
        records().set(map + ".r" + r + ".team", team);
        String data = records().saveToString();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                java.nio.file.Files.writeString(recordFile.toPath(), data);
            } catch (IOException ex) {
                plugin.getLogger().warning("records.yml: " + ex.getMessage());
            }
        });
        return true;
    }

    private final ZombiesPlugin plugin;
    private final File file;
    private YamlConfiguration yaml;

    public Stats(ZombiesPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "stats.yml");
        yaml = YamlConfiguration.loadConfiguration(file);
    }

    /** Rohdaten (für Erfolge/Aufgaben/Prestige). */
    public YamlConfiguration data() {
        return yaml;
    }

    public int prestige(UUID id) {
        return prestigeCache.computeIfAbsent(id, k -> yaml.getInt(k + ".prestige"));
    }

    private final java.util.Map<UUID, Integer> prestigeCache = new java.util.concurrent.ConcurrentHashMap<>();

    /** Prestige: Level auf 1, Prestige +1. */
    public void doPrestige(UUID id) {
        yaml.set(id + ".prestige", yaml.getInt(id + ".prestige") + 1);
        yaml.set(id + ".xp", 0);
        prestigeCache.remove(id);
        levelCache.remove(id);
        saveAsync();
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
        e.damage = c.getLong("damage");
        e.bestKills = c.getInt("best-kills");
        e.mvps = c.getInt("mvps");
        e.soloGames = c.getInt("solo.games");
        e.soloBestRound = c.getInt("solo.best-round");
        e.soloKills = c.getInt("solo.kills");
        e.soloHeadshots = c.getInt("solo.headshots");
        e.xp = c.getLong("xp");
        return e;
    }

    /** Beste Spieler: höchste Runde, dann Siege, dann Kills. */
    public java.util.List<Entry> top(int n) {
        java.util.List<Entry> all = new java.util.ArrayList<>();
        for (String k : yaml.getKeys(false)) {
            if (k.length() != 36) continue;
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

    /** Am Ende (oder beim Verlassen) einer Partie. finished = Partie regulär beendet. @return Stand VOR dem Eintragen */
    public Entry record(ZPlayer z, int round, boolean win, boolean finished) {
        return record(z, round, win, finished, false, false);
    }

    public Entry record(ZPlayer z, int round, boolean win, boolean finished, boolean solo, boolean mvp) {
        Entry e = get(z.id);
        if (z.recorded) return e;
        z.recorded = true;
        String p = z.id + ".";
        yaml.set(p + "name", z.name);
        if (solo) {
            yaml.set(p + "solo.games", e.soloGames + 1);
            yaml.set(p + "solo.best-round", Math.max(e.soloBestRound, round));
            yaml.set(p + "solo.kills", e.soloKills + z.kills);
            yaml.set(p + "solo.headshots", e.soloHeadshots + z.headshots);
            return e;
        }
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
        yaml.set(p + "damage", e.damage + Math.round(z.damage));
        yaml.set(p + "best-kills", Math.max(e.bestKills, z.kills));
        if (mvp) yaml.set(p + "mvps", e.mvps + 1);
        return e;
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
