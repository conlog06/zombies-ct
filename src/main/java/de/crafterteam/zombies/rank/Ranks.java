package de.crafterteam.zombies.rank;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ränge genau wie im LobbySystem: erster Rang, dessen Permission der Spieler hat (lobbysystem.rank.&lt;key&gt;),
 * in der Reihenfolge aus config.yml (ranks.list – Standard = LobbySystem-Ränge).
 * Mit geladenem Netzwerk-Pack wird das Rang-Badge gezeigt, sonst der Text-Prefix. Optional Quelle LuckPerms.
 * Gilt für Tab-Liste, Nametag, Seitenleiste und (falls aktiviert) den Chat.
 */
public final class Ranks implements Listener {

    public static final UUID NETWORK_PACK = UUID.nameUUIDFromBytes("lobbysystem-pack".getBytes());

    private static final Map<String, String> BADGES = Map.ofEntries(
            Map.entry("owner", "\ue100"), Map.entry("leitung", "\ue101"), Map.entry("admin", "\ue102"), Map.entry("dev", "\ue103"),
            Map.entry("mod", "\ue104"), Map.entry("sup", "\ue105"), Map.entry("builder", "\ue106"), Map.entry("content", "\ue107"),
            Map.entry("youtuber", "\ue108"), Map.entry("premiumplus", "\ue109"), Map.entry("premium", "\ue10a"), Map.entry("vip", "\ue10b"),
            Map.entry("spieler", "\ue10c"), Map.entry("team", "\ue10d"), Map.entry("elite", "\ue10e"), Map.entry("legende", "\ue10f"),
            Map.entry("kek", "\ue110"), Map.entry("srmod", "\ue111"));

    /** Ein Rang (wie ranks.json im LobbySystem). */
    public record Rank(String key, String name, String permission, String prefix, String color, String display, String badge, int priority) {
    }

    private final ZombiesPlugin plugin;
    private final Set<UUID> networkPack = ConcurrentHashMap.newKeySet();
    private final Map<String, String> applied = new ConcurrentHashMap<>();
    private final Map<UUID, String> tabSig = new ConcurrentHashMap<>();
    private final List<Rank> ranks = new ArrayList<>();
    private LuckPermsHook lp;

    public Ranks(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        load();
        if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
            try {
                lp = new LuckPermsHook();
            } catch (Throwable t) {
                plugin.getLogger().warning("LuckPerms konnte nicht angebunden werden: " + t.getMessage());
            }
        }
        plugin.getLogger().info(ranks.size() + " Ränge geladen (Quelle: " + source() + ").");
        Bukkit.getScheduler().runTaskTimer(plugin, this::applyAll, 40L, 40L);
    }

    public void load() {
        ranks.clear();
        List<Map<?, ?>> list = plugin.getConfig().getMapList("ranks.list");
        int i = 0;
        for (Map<?, ?> m : list) {
            String key = str(m, "key", "r" + i);
            ranks.add(new Rank(key, str(m, "name", key), str(m, "permission", ""), str(m, "prefix", ""), str(m, "color", "gray"),
                    str(m, "display", str(m, "name", key)), str(m, "badge", ""), i++));
        }
        if (ranks.stream().noneMatch(r -> r.permission.isBlank()))
            ranks.add(new Rank("spieler", "Spieler", "", "<gray>", "gray", "<gray>Spieler", "none", i));
        applied.clear();
        tabSig.clear();
        cache.clear();
    }

    private static String str(Map<?, ?> m, String k, String def) {
        Object v = m.get(k);
        return v == null ? def : String.valueOf(v);
    }

    private String source() {
        return plugin.getConfig().getString("ranks.source", "permission");
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("ranks.enabled", true);
    }

    public void networkPack(UUID id, boolean loaded) {
        if (loaded) networkPack.add(id);
        else networkPack.remove(id);
    }

    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent e) {
        if (!NETWORK_PACK.equals(e.getID())) return;
        if (e.getStatus() == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED) networkPack.add(e.getPlayer().getUniqueId());
        else if (e.getStatus() != PlayerResourcePackStatusEvent.Status.ACCEPTED && e.getStatus() != PlayerResourcePackStatusEvent.Status.DOWNLOADED)
            networkPack.remove(e.getPlayer().getUniqueId());
    }

    // ── Rang bestimmen ───────────────────────────────────────────────

    private final Map<UUID, Object[]> cache = new ConcurrentHashMap<>();

    public Rank rank(Player p) {
        Object[] c = cache.get(p.getUniqueId());
        long now = System.currentTimeMillis();
        if (c != null && (long) c[1] > now) return (Rank) c[0];
        Rank r = resolve(p);
        cache.put(p.getUniqueId(), new Object[]{r, now + 5000L});
        return r;
    }

    /** Woher der Rang kam (für /zb rang). */
    public String why(Player p) {
        Rank r = resolve(p);
        if (r.permission.isBlank()) return "kein Rang gefunden (Standard)";
        if (p.hasPermission(r.permission)) return "Permission " + r.permission;
        return "LuckPerms (Gruppe/Recht unabhängig vom Server-Kontext)";
    }

    private Rank resolve(Player p) {
        if ("luckperms".equalsIgnoreCase(source()) && lp != null) {
            String group = lp.group(p);
            for (Rank r : ranks) if (r.key.equalsIgnoreCase(group) || r.name.equalsIgnoreCase(group)) return r;
            String pre = lp.prefix(p);
            return new Rank(group, lp.groupDisplay(p), "", pre.isBlank() ? "<gray>" : pre + " ", "gray", lp.groupDisplay(p), group, 99);
        }
        // 1) normale Permission (wie LobbySystem)
        for (Rank r : ranks) if (!r.permission.isBlank() && p.hasPermission(r.permission)) return r;
        // 2) LuckPerms ohne Kontext: Rang nur auf der Lobby vergeben (server=lobby) oder als Gruppe gleichen Namens
        if (lp != null) {
            try {
                Set<String> n = lp.nodes(p);
                for (Rank r : ranks) {
                    if (r.permission.isBlank()) continue;
                    if (n.contains(r.permission.toLowerCase()) || n.contains("g:" + r.key.toLowerCase())
                            || n.contains("g:" + r.name.toLowerCase().replace("+", "plus"))) return r;
                }
                // 3) Gruppe mit eigenem LuckPerms-Prefix, die nicht in der Liste steht
                String pre = lp.prefix(p);
                if (!pre.isBlank()) {
                    String g = lp.group(p);
                    return new Rank(g, lp.groupDisplay(p), "lp:" + g, pre + " ", "gray", lp.groupDisplay(p), g, 98);
                }
            } catch (Throwable t) {
                // LuckPerms noch nicht bereit
            }
        }
        for (Rank r : ranks) if (r.permission.isBlank()) return r;
        return ranks.get(ranks.size() - 1);
    }

    /** Badge-Key wie im LobbySystem (SidebarManager.badgeKey). */
    public static String badgeKey(Rank r) {
        if (r.badge != null && !r.badge.isBlank()) return r.badge.trim().toLowerCase();
        String n = (r.key + "").toLowerCase().replace("+", "plus").replaceAll("[^a-z]", "");
        return switch (n) {
            case "developer", "entwickler" -> "dev";
            case "moderator" -> "mod";
            case "srmoderator", "seniormoderator" -> "srmod";
            case "supporter", "srsupporter" -> "sup";
            case "inhaber", "besitzer" -> "owner";
            case "contentcreator", "creator" -> "content";
            case "youtube", "streamer" -> "youtuber";
            case "spieler", "default", "member", "mitglied", "user" -> "none";
            default -> n;
        };
    }

    /** Rang vor dem Namen – Badge (mit Pack) oder Text-Prefix; leer, wenn der Rang keinen hat. */
    public Component prefix(Player p) {
        if (!enabled()) return Component.empty();
        Rank r = rank(p);
        String badge = BADGES.get(badgeKey(r));
        if (badge != null && networkPack.contains(p.getUniqueId()) && plugin.getConfig().getBoolean("ranks.badges", true))
            return Component.text(badge, NamedTextColor.WHITE).append(Component.space());
        String pre = r.prefix == null ? "" : r.prefix;
        Component c = Msg.mm(pre);
        // nur Farbe, kein Text → kein führendes Leerzeichen
        return Msg.plain(c).isBlank() ? Component.empty() : c;
    }

    public TextColor nameColor(Player p) {
        Rank r = rank(p);
        if (r.color == null || r.color.isBlank()) return NamedTextColor.GRAY;
        if (r.color.startsWith("#")) {
            TextColor t = TextColor.fromHexString(r.color);
            return t == null ? NamedTextColor.GRAY : t;
        }
        NamedTextColor n = NamedTextColor.NAMES.value(r.color.toLowerCase());
        return n == null ? NamedTextColor.GRAY : n;
    }

    /** Spielername in Rang-Farbe als MiniMessage (für Seitenleiste/Nachrichten). */
    public String coloredName(Player p) {
        TextColor c = nameColor(p);
        return "<" + c.asHexString() + ">" + Msg.esc(p.getName()) + "</" + c.asHexString() + ">";
    }

    /** Prefix + Name für den Chat. */
    public Component display(Player p) {
        return prefix(p).append(Component.text(p.getName(), nameColor(p)));
    }

    public Component suffix(Player p) {
        Component s = Component.empty();
        String tag = plugin.proxy().clanTag(p.getUniqueId());
        if (tag != null && plugin.getConfig().getBoolean("tablist.clantag", true))
            s = s.append(Msg.mm(" <dark_gray>[<yellow>" + Msg.esc(tag) + "<dark_gray>]"));
        if (plugin.getConfig().getBoolean("levels.show-in-tab", true)) {
            int pr = plugin.stats().prestige(p.getUniqueId());
            s = s.append(Msg.mm(" " + (pr > 0 ? "<gold>★" + pr + "<dark_gray>·" : "<dark_gray>✦") + "<gray>" + plugin.stats().level(p.getUniqueId())));
        }
        return s;
    }

    public int order(Player p) {
        return Math.max(0, Math.min(999, 999 - rank(p).priority));
    }

    // ── Anwenden ─────────────────────────────────────────────────────

    /** Alle 2 s: Tab-Name & Nametag-Teams – nur bei Änderung. */
    public void applyAll() {
        // gemeinsamer Server: Tab-Liste und Nametags gehören dem Server, nicht Zombies
        if (!enabled() || de.crafterteam.zombies.util.TurnierHook.shared()) return;
        Set<Scoreboard> boards = new HashSet<>();
        boards.add(Bukkit.getScoreboardManager().getMainScoreboard());
        for (Player p : Bukkit.getOnlinePlayers()) boards.add(p.getScoreboard());
        var gson = net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Rank r = rank(p);
            Component pre = prefix(p);
            Component suf = suffix(p);
            TextColor color = nameColor(p);
            String sig = gson.serialize(pre.append(suf)) + color + r.priority;
            Component tab = pre.append(Component.text(p.getName(), color)).append(suf);
            // Andere Plugins (z. B. BungeeSystemAddon „clantag-in-tab“) überschreiben den Tab-Namen → immer prüfen
            if (!sig.equals(tabSig.get(p.getUniqueId())) || !tab.equals(p.playerListName())) {
                tabSig.put(p.getUniqueId(), sig);
                p.playerListName(tab);
                p.setPlayerListOrder(order(p));
            }
            String name = "z" + String.format("%03d", r.priority) + p.getUniqueId().toString().replace("-", "").substring(0, 12);
            for (Scoreboard sb : boards) {
                String key = System.identityHashCode(sb) + ":" + p.getUniqueId();
                Team cur = sb.getEntryTeam(p.getName());
                if (cur != null && cur.getName().equals(name) && sig.equals(applied.get(key))) continue;
                if (cur != null && !cur.getName().equals(name)) {
                    if (cur.getName().startsWith("z")) cur.removeEntry(p.getName());
                    else continue;
                }
                Team t = sb.getTeam(name);
                if (t == null) t = sb.registerNewTeam(name);
                t.prefix(pre);
                t.suffix(suf);
                NamedTextColor nc = NamedTextColor.nearestTo(color);
                t.color(nc);
                if (!t.hasEntry(p.getName())) t.addEntry(p.getName());
                applied.put(key, sig);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        networkPack.remove(id);
        tabSig.remove(id);
        cache.remove(id);
        applied.keySet().removeIf(k -> k.endsWith(id.toString()));
        List<Scoreboard> all = new ArrayList<>();
        all.add(Bukkit.getScoreboardManager().getMainScoreboard());
        for (var g : plugin.games().all()) all.add(g.board());
        for (Scoreboard sb : all) {
            Team t = sb.getEntryTeam(e.getPlayer().getName());
            if (t == null || !t.getName().startsWith("z")) continue;
            t.removeEntry(e.getPlayer().getName());
            if (t.getEntries().isEmpty()) t.unregister();
        }
    }
}
