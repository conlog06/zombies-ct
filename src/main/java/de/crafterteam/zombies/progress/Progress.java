package de.crafterteam.zombies.progress;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.game.ZPlayer;
import de.crafterteam.zombies.stats.Stats;
import de.crafterteam.zombies.util.Msg;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.function.ToLongFunction;

/**
 * Erfolge (einmalig, mit Coins) und Tagesaufgaben (3 pro Tag und Spieler).
 * Gespeichert in stats.yml unter &lt;uuid&gt;.achievements bzw. &lt;uuid&gt;.daily.
 */
public final class Progress {

    /** Werte einer Partie für die Prüfung. */
    public record GameResult(ZPlayer z, int round, boolean win, boolean mvp, boolean solo, String map) {
    }

    public record Achievement(String id, String name, String desc, int coins, java.util.function.BiPredicate<Stats.Entry, GameResult> done) {
    }

    public record Quest(String id, String text, int goal, int coins, ToLongFunction<GameResult> gain, boolean max) {
    }

    public static final List<Achievement> ACHIEVEMENTS = List.of(
            new Achievement("erster_kill", "Erstes Blut", "Töte deinen ersten Gegner", 50, (e, r) -> e.kills >= 1),
            new Achievement("kills_100", "Zombiejäger", "Töte 100 Gegner", 150, (e, r) -> e.kills >= 100),
            new Achievement("kills_1000", "Schlächter", "Töte 1.000 Gegner", 500, (e, r) -> e.kills >= 1000),
            new Achievement("kills_10000", "Apokalypse", "Töte 10.000 Gegner", 2500, (e, r) -> e.kills >= 10000),
            new Achievement("head_100", "Scharfschütze", "100 Kopfschuss-Treffer", 200, (e, r) -> e.headshots >= 100),
            new Achievement("head_1000", "Kopfgeldjäger", "1.000 Kopfschuss-Treffer", 750, (e, r) -> e.headshots >= 1000),
            new Achievement("revive_10", "Sanitäter", "Belebe 10 Mitspieler wieder", 150, (e, r) -> e.revives >= 10),
            new Achievement("revive_100", "Lebensretter", "Belebe 100 Mitspieler wieder", 750, (e, r) -> e.revives >= 100),
            new Achievement("round_10", "Überlebender", "Erreiche Runde 10", 150, (e, r) -> e.bestRound >= 10),
            new Achievement("round_20", "Veteran", "Erreiche Runde 20", 400, (e, r) -> e.bestRound >= 20),
            new Achievement("win", "Legende", "Überlebe alle 30 Runden", 1000, (e, r) -> e.wins >= 1),
            new Achievement("round_40", "Unaufhaltsam", "Erreiche Runde 40 (Endlos-Modus)", 1500, (e, r) -> e.bestRound >= 40),
            new Achievement("mvp", "Teamstütze", "Werde MVP einer Partie", 150, (e, r) -> e.mvps >= 1),
            new Achievement("mvp_25", "Anführer", "Werde 25× MVP", 750, (e, r) -> e.mvps >= 25),
            new Achievement("games_50", "Stammspieler", "Spiele 50 Partien", 400, (e, r) -> e.games >= 50),
            new Achievement("gold_100k", "Goldesel", "Verdiene insgesamt 100.000 Gold", 500, (e, r) -> e.gold >= 100_000),
            new Achievement("solo_15", "Einzelkämpfer", "Erreiche Runde 15 in der Solo-Übung", 400, (e, r) -> e.soloBestRound >= 15),
            new Achievement("flawless_10", "Unantastbar", "Erreiche Runde 10, ohne einmal am Boden zu sein", 500,
                    (e, r) -> r != null && r.round >= 10 && r.z.downs == 0),
            new Achievement("headkills_30", "Präzision", "30 Kopfschuss-Kills in einer Partie", 300, (e, r) -> r != null && r.z.headshotKills >= 30),
            new Achievement("combo_10", "Kettenreaktion", "10er Kill-Serie", 250, (e, r) -> r != null && r.z.bestCombo >= 10),
            new Achievement("geheimnis", "Geheimniskrämer", "Finde alle Artefakte einer Partie", 500, (e, r) -> r != null && r.z.secret),
            new Achievement("level_10", "Aufsteiger", "Erreiche Level 10", 300, (e, r) -> e.level() >= 10),
            new Achievement("level_25", "Profi", "Erreiche Level 25", 750, (e, r) -> e.level() >= 25));

    public static final List<Quest> QUESTS = List.of(
            new Quest("kills", "Töte %d Gegner", 150, 150, r -> r.z.kills, false),
            new Quest("headshots", "Erziele %d Kopfschuss-Treffer", 60, 150, r -> r.z.headshots, false),
            new Quest("revives", "Belebe %d Mitspieler wieder", 3, 150, r -> r.z.revives, false),
            new Quest("round", "Erreiche Runde %d", 12, 200, r -> r.round, true),
            new Quest("games", "Spiele %d Partien", 3, 100, r -> 1, false),
            new Quest("lucky", "Öffne %d× die Glückskiste", 3, 100, r -> r.z.luckyOpened, false),
            new Quest("doors", "Öffne %d Türen", 5, 100, r -> r.z.doorsOpened, false),
            new Quest("traps", "Aktiviere %d Fallen", 2, 150, r -> r.z.trapsUsed, false),
            new Quest("upgrade", "Veredle %d Waffen", 1, 150, r -> r.z.upgrades, false),
            new Quest("headkills", "Erziele %d Kopfschuss-Kills", 25, 150, r -> r.z.headshotKills, false),
            new Quest("damage", "Verursache %d Schaden", 8000, 150, r -> Math.round(r.z.damage), false));

    private final ZombiesPlugin plugin;

    public Progress(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    private YamlConfiguration y() {
        return plugin.stats().data();
    }

    public static String today() {
        return LocalDate.now(ZoneId.of("Europe/Berlin")).toString();
    }

    public boolean has(UUID id, String achievement) {
        return y().getStringList(id + ".achievements").contains(achievement);
    }

    /** Die 3 Tagesaufgaben eines Spielers (fest pro Tag). */
    public List<Quest> daily(UUID id) {
        List<Quest> pool = new ArrayList<>(QUESTS);
        Random r = new Random((id.toString() + today()).hashCode());
        java.util.Collections.shuffle(pool, r);
        return pool.subList(0, Math.min(3, pool.size()));
    }

    public long dailyProgress(UUID id, Quest q) {
        return y().getLong(id + ".daily." + today() + "." + q.id());
    }

    /**
     * Nach einer Partie: Erfolge und Tagesaufgaben prüfen. Gibt Chat-Zeilen für die Auswertung zurück und
     * schreibt Coins gut.
     */
    public List<String> afterGame(GameResult r) {
        List<String> out = new ArrayList<>();
        if (!plugin.getConfig().getBoolean("progress.enabled", true)) return out;
        UUID id = r.z().id;
        YamlConfiguration y = y();
        Stats.Entry e = plugin.stats().get(id);
        int coins = 0;
        // Erfolge
        List<String> got = new ArrayList<>(y.getStringList(id + ".achievements"));
        for (Achievement a : ACHIEVEMENTS) {
            if (got.contains(a.id())) continue;
            boolean ok;
            try {
                ok = a.done().test(e, r.solo() ? null : r);
            } catch (RuntimeException ex) {
                ok = false;
            }
            if (!ok) continue;
            got.add(a.id());
            coins += a.coins();
            out.add("<acc>🏅 Erfolg: <txt><b>" + a.name() + "</b> <dim>– " + a.desc() + " <acc>+" + a.coins() + " Coins");
        }
        y.set(id + ".achievements", got);
        // Tagesaufgaben (nicht in Solo)
        if (!r.solo()) {
            String base = id + ".daily." + today() + ".";
            // alte Tage aufräumen
            var dsec = y.getConfigurationSection(id + ".daily");
            if (dsec != null) for (String day : dsec.getKeys(false)) if (!day.equals(today())) y.set(id + ".daily." + day, null);
            for (Quest q : daily(id)) {
                long before = y.getLong(base + q.id());
                if (before >= q.goal()) continue;
                long gain = q.gain().applyAsLong(r);
                long now = q.max() ? Math.max(before, gain) : before + gain;
                y.set(base + q.id(), now);
                if (now >= q.goal()) {
                    coins += q.coins();
                    plugin.stats().addXp(id, r.z().name, plugin.getConfig().getInt("progress.daily-xp", 50));
                    out.add("<info>✔ Tagesaufgabe: <txt>" + String.format(q.text(), q.goal()) + " <acc>+" + q.coins() + " Coins <info>+"
                            + plugin.getConfig().getInt("progress.daily-xp", 50) + " XP");
                }
            }
        }
        if (coins > 0) plugin.lobbyBridge().addCoins(id, r.z().name, coins);
        return out;
    }

    // ── Saison-Pass ──────────────────────────────────────────────────

    public static String season() {
        var d = LocalDate.now(ZoneId.of("Europe/Berlin"));
        return d.getYear() + "-" + String.format("%02d", d.getMonthValue());
    }

    public int tierXp() {
        return Math.max(1, plugin.getConfig().getInt("season.xp-per-tier", 400));
    }

    public int maxTier() {
        return plugin.getConfig().getInt("season.tiers", 30);
    }

    public long seasonXp(UUID id) {
        return y().getLong(id + ".season." + season());
    }

    public int tier(UUID id) {
        return (int) Math.min(maxTier(), seasonXp(id) / tierXp());
    }

    /** Belohnung einer Stufe (Text). */
    public String reward(int tier) {
        if (tier == 10) return "Kill-Effekt „Saison-Krone“";
        if (tier == 20) return "Schuss-Spur „Saison-Funken“";
        if (tier == maxTier()) return "Waffen-Skin „Saison-Neon“ + 1.000 Coins";
        return (tier % 5 == 0 ? 150 : 50) + " Coins";
    }

    /** Saison-XP gutschreiben und neue Stufen belohnen. */
    public List<String> addSeason(ZPlayer z, long xp) {
        List<String> out = new ArrayList<>();
        if (!plugin.getConfig().getBoolean("season.enabled", true) || xp <= 0) return out;
        UUID id = z.id;
        int before = tier(id);
        y().set(id + ".season." + season(), seasonXp(id) + xp);
        // alte Saisons entfernen
        var sec = y().getConfigurationSection(id + ".season");
        if (sec != null) for (String k : sec.getKeys(false)) if (!k.equals(season())) y().set(id + ".season." + k, null);
        int after = tier(id);
        int coins = 0;
        for (int t = before + 1; t <= after; t++) {
            var cos = plugin.cosmetics();
            if (t == 10) cos.grant(id, de.crafterteam.zombies.cosmetic.Cosmetics.Cosmetic.SAISONKRONE);
            else if (t == 20) cos.grant(id, de.crafterteam.zombies.cosmetic.Cosmetics.Cosmetic.SAISONFUNKEN);
            else if (t == maxTier()) {
                cos.grant(id, de.crafterteam.zombies.cosmetic.Cosmetics.Cosmetic.SAISON);
                coins += 1000;
            } else coins += t % 5 == 0 ? 150 : 50;
            out.add("<light_purple>🎟 Saison-Stufe " + t + "! <txt>" + reward(t));
        }
        if (coins > 0) plugin.lobbyBridge().addCoins(id, z.name, coins);
        return out;
    }

    public void notify(Player p, List<String> lines) {
        if (lines.isEmpty()) return;
        for (String l : lines) p.sendMessage(Msg.mm("  " + l));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.3f);
    }
}
