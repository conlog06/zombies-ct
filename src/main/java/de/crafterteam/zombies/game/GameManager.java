package de.crafterteam.zombies.game;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.content.Theme;
import de.crafterteam.zombies.map.ZMap;
import de.crafterteam.zombies.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Eine Partie je spielbarer Map – mehrere Maps = mehrere parallele Partien. */
public final class GameManager {

    private final ZombiesPlugin plugin;
    private final List<Game> games = new ArrayList<>();
    private int nextId = 1;

    public GameManager(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        shutdown();
        nextId = 1;
        try {
            de.crafterteam.zombies.map.MapImporter.autoImport(plugin);
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Automatischer Map-Import fehlgeschlagen: " + ex.getMessage());
        }
        for (ZMap m0 : new ArrayList<>(plugin.maps().all())) {
            ZMap m = m0;
            if (plugin.getConfig().getStringList("disabled-maps").contains(m.id)) continue;
            if (m.bukkitWorld() == null && m.world != null && de.crafterteam.zombies.util.Worlds.exists(m.world)) {
                plugin.getLogger().info("Lade Map-Welt " + m.world + " …");
                World w = de.crafterteam.zombies.util.Worlds.load(m.world);
                if (w != null) m.world = w.getName();
            }
            ZMap up = de.crafterteam.zombies.map.MapImporter.upgrade(plugin, m);
            if (up != null) {
                plugin.maps().add(up);
                plugin.maps().save(up);
                m = up;
            }
            if (!m.playable()) {
                plugin.getLogger().warning("Map '" + m.id + "' ist noch nicht spielbar: " + m.problems());
                continue;
            }
            Theme t = plugin.content().theme(m.theme);
            if (t == null) {
                plugin.getLogger().warning("Map '" + m.id + "': unbekanntes Thema '" + m.theme + "'");
                continue;
            }
            games.add(new Game(plugin, nextId++, m, t));
            // Mehrere Partien pro Map: instances.<map>: N → Kopien der Welt (<welt>_2 …)
            int n = plugin.getConfig().getInt("instances." + m.id, 1);
            for (int i = 2; i <= n; i++) {
                try {
                    World src = m.bukkitWorld();
                    if (src == null) break;
                    String wn = m.world + "_" + i;
                    World w = de.crafterteam.zombies.util.Worlds.copy(src, wn);
                    if (w == null) continue;
                    ZMap c = ZMap.load(new java.io.File(plugin.getDataFolder(), "maps/" + m.id + ".yml"), m.id + "-" + i);
                    c.instanceOf = m.id;
                    c.world = w.getName();
                    c.display = m.display + " #" + i;
                    games.add(new Game(plugin, nextId++, c, t));
                    plugin.getLogger().info("Zusätzliche Partie: " + c.display + " (Welt " + w.getName() + ")");
                } catch (Exception ex) {
                    plugin.getLogger().warning("Kopie " + i + " von " + m.id + " fehlgeschlagen: " + ex.getMessage());
                }
            }
        }
        plugin.getLogger().info(games.size() + " Zombies-Partie(n) bereit.");
    }

    public void shutdown() {
        for (Game g : games) g.shutdown();
        games.clear();
    }

    public List<Game> all() {
        return games;
    }

    public Game get(Player p) {
        for (Game g : games) if (g.zp(p) != null) return g;
        return null;
    }

    public Game byId(int id) {
        for (Game g : games) if (g.id == id) return g;
        return null;
    }

    public Game byMap(String map) {
        for (Game g : games) if (g.map.id.equalsIgnoreCase(map)) return g;
        return null;
    }

    public Game byWorld(World w) {
        for (Game g : games) if (g.world() == w) return g;
        return null;
    }

    /** Beste offene Partie: die vollste, die noch Platz hat. */
    public boolean quickJoin(Player p) {
        Game best = games.stream().filter(Game::joinable)
                .max(Comparator.comparingInt(Game::playerCount)).orElse(null);
        if (best == null) {
            Msg.send(p, games.isEmpty() ? "<bad>Kein Zombies-Spielmodus verfügbar." : "<bad>Gerade ist keine Partie frei.");
            // Spielmodus-Server: zurück zur Lobby statt im Leeren zu stehen
            if (plugin.network().serverMode() && plugin.getConfig().getBoolean("server-mode.no-game-to-lobby", true)) {
                Msg.send(p, "<mut>Du wirst zur Lobby geschickt …");
                org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (p.isOnline() && get(p) == null && !plugin.network().toLobbyServer(p)) plugin.network().toFallback(p);
                }, 40L);
            }
            return false;
        }
        return join(p, best);
    }

    public Game spectating(Player p) {
        for (Game g : games) if (g.isSpectator(p)) return g;
        return null;
    }

    /** Zuschauen (volle oder laufende Partie). */
    public boolean spectate(Player p, Game g) {
        Game cur = get(p);
        if (cur == g) return true;
        if (cur != null) cur.leave(p, false);
        Game sp = spectating(p);
        if (sp != null) sp.unspectate(p);
        boolean ok = g.spectate(p);
        if (ok) changed();
        return ok;
    }

    public boolean join(Player p, Game g) {
        Game cur = get(p);
        if (cur == g) return true;
        if (!g.joinable()) {
            // Voll / läuft schon: warnen und Zuschauen anbieten
            String why = g.state() == Game.State.RUNNING ? "läuft gerade <dim>(Runde " + g.round() + ")" : "ist voll <dim>(" + g.playerCount() + "/" + g.maxPlayers() + ")";
            Msg.send(p, "<bad>⚠ " + Msg.esc(g.map.display) + " " + why + "<bad>. "
                    + "<click:run_command:'/zombies spectate " + g.map.id + "'><hover:show_text:'<mut>Als Zuschauer beitreten'><info>[Zuschauen]</info></hover></click> "
                    + "<click:run_command:'/zombies maps'><hover:show_text:'<mut>Andere Map wählen'><pri>[Andere Map]</pri></hover></click>");
            p.playSound(p.getLocation(), org.bukkit.Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            return false;
        }
        if (cur != null) cur.leave(p, false);
        Game sp = spectating(p);
        if (sp != null) sp.unspectate(p);
        boolean ok = g.join(p);
        if (ok) {
            if (de.crafterteam.zombies.util.TurnierHook.shared() && !plugin.pack().loaded(p)) plugin.pack().send(p);
            Msg.send(p, "<ok>Du bist <pri>" + Msg.esc(g.map.display) + " <mut>(" + g.theme.name + ")<ok> beigetreten.");
            changed();
        }
        return ok;
    }

    /** Wiedereinstieg nach Verbindungsabbruch. @return true wenn der Spieler zurück in seiner Partie ist */
    public boolean tryRejoin(Player p) {
        for (Game g : games) if (g.rejoin(p)) return true;
        return false;
    }

    /** Wunsch aus der Lobby (LobbySystem → Lobby-Auswahl). */
    public void joinRequested(Player p, int lobbyId) {
        Game g = byId(lobbyId);
        if (g != null && g.joinable()) join(p, g);
        else if (g != null && g.state() != Game.State.ENDING) {
            // In der Lobby "Zuschauen" gewählt (Partie voll oder läuft)
            Msg.send(p, "<mut>" + Msg.esc(g.map.display) + " ist voll oder läuft schon – du schaust zu.");
            spectate(p, g);
        } else quickJoin(p);
    }

    public void leave(Player p) {
        Game g = get(p);
        if (g != null) {
            g.leave(p, false);
            changed();
        }
        Game sp = spectating(p);
        if (sp != null) {
            sp.unspectate(p);
            changed();
        }
    }

    public void changed() {
        // Die Lobby-Brücke liest den Zustand regelmäßig selbst. Hier: Tab/Sichtbarkeit pro Map aktualisieren.
        if (plugin.isEnabled()) org.bukkit.Bukkit.getScheduler().runTask(plugin, this::refreshVisibility);
    }

    /** Gruppe eines Spielers: Partie-ID (Spieler oder Zuschauer), 0 = in keiner Partie. */
    public int group(Player p) {
        for (Game g : games) if (g.zp(p) != null || g.isSpectator(p)) return g.id;
        return 0;
    }

    /**
     * Pro Map eigene Tab-Liste: Spieler sehen nur Mitspieler/Zuschauer ihrer Partie (auch nicht in der Welt).
     * Wer in keiner Partie ist, sieht nur andere ohne Partie. Abschaltbar: tablist.per-game: false
     */
    public void refreshVisibility() {
        boolean perGame = plugin.getConfig().getBoolean("tablist.per-game", true);
        java.util.List<Player> online = new java.util.ArrayList<>(org.bukkit.Bukkit.getOnlinePlayers());
        java.util.Map<Player, Integer> grp = new java.util.HashMap<>();
        for (Player p : online) grp.put(p, perGame ? group(p) : 0);
        for (Player viewer : online) {
            if (viewer.hasPermission("zombies.seeall") && viewer.getGameMode() == org.bukkit.GameMode.CREATIVE) continue;
            for (Player other : online) {
                if (viewer == other) continue;
                boolean show = grp.get(viewer).equals(grp.get(other));
                boolean sees = viewer.canSee(other);
                if (show && !sees) viewer.showPlayer(plugin, other);
                else if (!show && sees) viewer.hidePlayer(plugin, other);
            }
        }
    }

    /** Partie-Kollegen (für Chat pro Map). */
    public boolean sameGroup(Player a, Player b) {
        if (!plugin.getConfig().getBoolean("tablist.per-game", true)) return true;
        return group(a) == group(b);
    }
}
