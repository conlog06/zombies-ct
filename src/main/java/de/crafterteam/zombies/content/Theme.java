package de.crafterteam.zombies.content;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ein Map-Thema (Totenstadt, Blutvilla): Gegner-Wellen je Runde. */
public final class Theme {

    public record Entry(String mob, int count) {
    }

    public final String id, name, description;
    public final int rounds;
    private final Map<Integer, List<Entry>> waves = new LinkedHashMap<>();

    public Theme(String id, ConfigurationSection c) {
        this.id = id;
        name = c.getString("name", id);
        description = c.getString("description", "");
        ConfigurationSection r = c.getConfigurationSection("rounds");
        int max = 0;
        if (r != null) for (String key : r.getKeys(false)) {
            int n;
            try {
                n = Integer.parseInt(key);
            } catch (NumberFormatException e) {
                continue;
            }
            List<Entry> list = new ArrayList<>();
            for (String part : r.getString(key, "").split(",")) {
                String[] p = part.trim().split(":");
                if (p[0].isBlank()) continue;
                int count = 1;
                try {
                    if (p.length > 1) count = Integer.parseInt(p[1].trim());
                } catch (NumberFormatException ignored) {
                }
                list.add(new Entry(p[0].trim().toLowerCase(), count));
            }
            waves.put(n, list);
            max = Math.max(max, n);
        }
        rounds = c.getInt("max-rounds", max);
    }

    /**
     * Welle für eine Runde. Hinter der letzten definierten Runde (Endlos-Modus) werden die letzten 5 Runden
     * wiederholt – mit mehr Gegnern, Bosse ausgenommen.
     */
    public List<Entry> wave(int round, Map<String, MobType> mobs) {
        List<Entry> w = waves.get(round);
        if (w != null) return w;
        int last = waves.keySet().stream().mapToInt(Integer::intValue).max().orElse(1);
        int base = last - 4 + ((round - last - 1) % 5 + 5) % 5;
        List<Entry> src = waves.getOrDefault(base, waves.getOrDefault(last, List.of(new Entry("streuner", 10))));
        double f = 1.0 + 0.08 * (round - last);
        List<Entry> out = new ArrayList<>();
        for (Entry e : src) {
            MobType t = mobs.get(e.mob);
            if (t != null && t.boss) continue;
            out.add(new Entry(e.mob, (int) Math.ceil(e.count * f)));
        }
        return out;
    }
}
