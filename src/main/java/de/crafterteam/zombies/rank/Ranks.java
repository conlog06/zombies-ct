package de.crafterteam.zombies.rank;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ränge wie im LobbySystem: LuckPerms-Hauptgruppe → Rang-Badge aus dem Netzwerk-Ressourcenpaket
 * (gleiche Glyphen wie LobbySystem), ohne Pack der LuckPerms-Präfix. Gilt für Tab-Liste & Nametag,
 * sortiert nach Gruppen-Gewicht, Clantag vom BungeeSystem dahinter.
 */
public final class Ranks implements Listener {

    /** ID des Netzwerk-Packs (LobbySystem/BungeeSystem-Addon). */
    public static final UUID NETWORK_PACK = UUID.nameUUIDFromBytes("lobbysystem-pack".getBytes());

    private static final Map<String, String> BADGES = Map.ofEntries(
            Map.entry("owner", ""), Map.entry("leitung", ""), Map.entry("admin", ""), Map.entry("dev", ""),
            Map.entry("mod", ""), Map.entry("sup", ""), Map.entry("builder", ""), Map.entry("content", ""),
            Map.entry("youtuber", ""), Map.entry("premiumplus", ""), Map.entry("premium", ""), Map.entry("vip", ""),
            Map.entry("spieler", ""), Map.entry("team", ""), Map.entry("elite", ""), Map.entry("legende", ""));

    private final ZombiesPlugin plugin;
    private final Set<UUID> networkPack = ConcurrentHashMap.newKeySet();
    private final Map<String, String> applied = new ConcurrentHashMap<>();
    private final Map<UUID, String> tabSig = new ConcurrentHashMap<>();

    private String sig(Player p) {
        return net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson().serialize(prefix(p).append(suffix(p))) + weight(p);
    }
    private LuckPermsHook lp;

    public Ranks(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
            try {
                lp = new LuckPermsHook();
                plugin.getLogger().info("LuckPerms gefunden – Ränge wie im LobbySystem aktiv.");
            } catch (Throwable t) {
                plugin.getLogger().warning("LuckPerms konnte nicht angebunden werden: " + t.getMessage());
            }
        }
        Bukkit.getScheduler().runTaskTimer(plugin, this::applyAll, 40L, 40L);
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("ranks.enabled", true);
    }

    /** Netzwerk-Pack ist geladen (Badges darstellbar) – vom Pack-Status oder der Proxy-Nachricht PACK. */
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

    /** Badge-Key wie im LobbySystem (SidebarManager.badgeKey). */
    public static String badgeKey(String group) {
        String n = group == null ? "" : group.toLowerCase().replace("+", "plus").replaceAll("[^a-z]", "");
        return switch (n) {
            case "developer", "entwickler" -> "dev";
            case "moderator", "srmoderator" -> "mod";
            case "supporter", "srsupporter" -> "sup";
            case "inhaber", "owner", "besitzer" -> "owner";
            case "contentcreator", "creator" -> "content";
            case "youtube", "streamer" -> "youtuber";
            case "spieler", "default", "member", "mitglied", "user" -> "none";
            default -> n;
        };
    }

    public static Component parse(String raw) {
        if (raw == null || raw.isEmpty()) return Component.empty();
        if (raw.indexOf('<') >= 0 && raw.indexOf('>') > raw.indexOf('<')) return MiniMessage.miniMessage().deserialize(raw);
        return LegacyComponentSerializer.builder().character('&').hexColors().build().deserialize(raw.replace('§', '&'));
    }

    /** Rang vor dem Namen (mit Leerzeichen) oder leer. */
    public Component prefix(Player p) {
        if (!enabled() || lp == null) return Component.empty();
        String key = badgeKey(lp.group(p));
        String badge = BADGES.get(key);
        if (badge != null && networkPack.contains(p.getUniqueId()) && plugin.getConfig().getBoolean("ranks.badges", true))
            return Component.text(badge, NamedTextColor.WHITE).append(Component.space());
        Component pre = parse(lp.prefix(p));
        return pre.equals(Component.empty()) ? pre : pre.append(Component.space());
    }

    /** Namensfarbe = letzte Farbe im LuckPerms-Präfix. */
    public TextColor nameColor(Player p) {
        if (lp == null) return NamedTextColor.WHITE;
        Component pre = parse(lp.prefix(p));
        TextColor[] last = {null};
        pre.iterable(net.kyori.adventure.text.ComponentIteratorType.DEPTH_FIRST).forEach(c -> {
            if (c.color() != null) last[0] = c.color();
        });
        return last[0] == null ? NamedTextColor.WHITE : last[0];
    }

    public Component suffix(Player p) {
        Component s = lp == null ? Component.empty() : parse(lp.suffix(p));
        String tag = plugin.proxy().clanTag(p.getUniqueId());
        if (tag != null && plugin.getConfig().getBoolean("tablist.clantag", true))
            s = s.append(Msg.mm(" <dim>[<acc>" + Msg.esc(tag) + "<dim>]"));
        return s;
    }

    public int weight(Player p) {
        return lp == null ? 0 : Math.max(0, Math.min(999, lp.weight(p)));
    }

    public String rankName(Player p) {
        return lp == null ? "" : lp.groupDisplay(p);
    }

    /** Alle 2 s: Tab-Name & Nametag-Teams auf allen genutzten Scoreboards. */
    public void applyAll() {
        if (!enabled()) return;
        Set<Scoreboard> boards = new HashSet<>();
        boards.add(Bukkit.getScoreboardManager().getMainScoreboard());
        for (Player p : Bukkit.getOnlinePlayers()) boards.add(p.getScoreboard());
        for (Player p : Bukkit.getOnlinePlayers()) {
            Component pre = prefix(p);
            Component suf = suffix(p);
            TextColor color = nameColor(p);
            int weight = weight(p);
            if (!sig(p).equals(tabSig.get(p.getUniqueId()))) {
                tabSig.put(p.getUniqueId(), sig(p));
                p.playerListName(pre.append(Component.text(p.getName(), color)).append(suf));
                p.setPlayerListOrder(weight);
            }
            String name = "z" + String.format("%03d", 999 - weight) + p.getUniqueId().toString().replace("-", "").substring(0, 12);
            String sig = net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson().serialize(pre.append(suf)) + color + weight;
            for (Scoreboard sb : boards) {
                String key = System.identityHashCode(sb) + ":" + p.getUniqueId();
                Team cur = sb.getEntryTeam(p.getName());
                if (cur != null && cur.getName().equals(name) && sig.equals(applied.get(key))) continue;   // unverändert → nichts senden
                applied.put(key, sig);
                if (cur != null && !cur.getName().equals(name)) {
                    if (cur.getName().startsWith("z")) cur.removeEntry(p.getName());
                    else continue;   // fremdes Team – nicht anfassen
                }
                Team t = sb.getTeam(name);
                if (t == null) t = sb.registerNewTeam(name);
                t.prefix(pre);
                t.suffix(suf);
                if (color instanceof NamedTextColor nc) t.color(nc);
                if (!t.hasEntry(p.getName())) t.addEntry(p.getName());
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        networkPack.remove(e.getPlayer().getUniqueId());
        tabSig.remove(e.getPlayer().getUniqueId());
        applied.keySet().removeIf(k -> k.endsWith(e.getPlayer().getUniqueId().toString()));
        Scoreboard main = Bukkit.getScoreboardManager().getMainScoreboard();
        Team t = main.getEntryTeam(e.getPlayer().getName());
        if (t != null && t.getName().startsWith("z")) {
            t.removeEntry(e.getPlayer().getName());
            if (t.getEntries().isEmpty()) t.unregister();
        }
    }
}
