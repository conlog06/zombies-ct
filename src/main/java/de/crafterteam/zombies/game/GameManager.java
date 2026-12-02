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

    public boolean join(Player p, Game g) {
        Game cur = get(p);
        if (cur == g) return true;
        if (cur != null) cur.leave(p, false);
        if (!g.joinable()) {
            Msg.send(p, "<bad>Diese Partie läuft bereits oder ist voll.");
            return false;
        }
        boolean ok = g.join(p);
        if (ok) {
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
        else quickJoin(p);
    }

    public void leave(Player p) {
        Game g = get(p);
        if (g != null) {
            g.leave(p, false);
            changed();
        }
    }

    public void changed() {
        // Die Lobby-Brücke liest den Zustand regelmäßig selbst – hier nur ein Haken für spätere Erweiterungen.
    }
}
