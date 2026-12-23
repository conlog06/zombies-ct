package de.crafterteam.zombies.network;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.game.Game;
import de.crafterteam.zombies.util.Loc;
import de.crafterteam.zombies.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * Spielmodus-Server (Auto-Join), BungeeCord/Velocity-Verbindung zur Lobby, Tab-Liste mit Clantag, MOTD.
 *
 * server-mode.enabled: Spieler landen beim Joinen direkt in einer Partie (Wunsch-Partie aus der Lobby-Auswahl).
 * bungee.enabled:      „Verlassen“ bzw. Partie-Ende schickt Spieler auf bungee.lobby-server.
 */
public final class Network implements Listener {

    private static final String CHANNEL = "BungeeCord";
    private final ZombiesPlugin plugin;

    public Network(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    public void init() {
        Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
    }

    public boolean serverMode() {
        // gemeinsamer Server mit dem Turnier-Plugin: niemanden automatisch übernehmen
        return plugin.getConfig().getBoolean("server-mode.enabled", false) && !de.crafterteam.zombies.util.TurnierHook.shared();
    }

    public boolean bungee() {
        String s = plugin.getConfig().getString("bungee.lobby-server", "");
        return plugin.getConfig().getBoolean("bungee.enabled", false) && s != null && !s.isBlank();
    }

    /** Auf den Lobby-Server schicken. @return false wenn Bungee aus ist */
    public boolean toLobbyServer(Player p) {
        if (de.crafterteam.zombies.util.TurnierHook.shared()) {
            // gemeinsamer Server: zurück in die Turnier-Lobby
            p.setGameMode(Bukkit.getDefaultGameMode());
            return de.crafterteam.zombies.util.TurnierHook.toLobby(p);
        }
        if (!bungee()) return false;
        return connect(p, plugin.getConfig().getString("bungee.lobby-server"));
    }

    public boolean connect(Player p, String server) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeUTF("Connect");
            out.writeUTF(server);
            p.sendPluginMessage(plugin, CHANNEL, bytes.toByteArray());
            Msg.send(p, "<mut>Verbinde zu <pri>" + Msg.esc(server) + "<mut> …");
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Ohne Bungee: zum Rückkehr-Punkt (fallback-location) bzw. Welt-Spawn. */
    public void toFallback(Player p) {
        String s = plugin.getConfig().getString("fallback-location", "");
        Location l = null;
        if (s != null && s.contains(":")) {
            World w = Bukkit.getWorld(s.substring(0, s.indexOf(':')));
            if (w != null) l = Loc.parse(w, s.substring(s.indexOf(':') + 1));
        }
        if (l == null) l = Bukkit.getWorlds().get(0).getSpawnLocation();
        p.teleport(l);
        p.setGameMode(GameMode.ADVENTURE);
    }

    public boolean handleLeave(Player p) {
        return toLobbyServer(p);
    }

    /** Nach dem Partie-Ende. */
    public void afterGame(Player p) {
        if (!p.isOnline()) return;
        String mode = plugin.getConfig().getString("server-mode.after-game", "requeue");
        if (serverMode() && "requeue".equalsIgnoreCase(mode)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && plugin.games().get(p) == null) plugin.games().quickJoin(p);
            }, 20L);
            return;
        }
        if (!toLobbyServer(p)) toFallback(p);
    }

    // ── Join / Quit ──────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        plugin.lobbyBridge().onJoin(p);
        updateTab(p);
        if (!de.crafterteam.zombies.util.TurnierHook.shared()) Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) plugin.pack().send(p);
        }, 30L);
        if (plugin.games().tryRejoin(p)) return;
        if (!serverMode()) return;
        p.setGameMode(GameMode.ADVENTURE);
        p.getInventory().clear();
        // Wunsch-Partie aus der Lobby-Auswahl? Sonst: Party-Mitglied suchen, sonst automatisch.
        plugin.lobbyBridge().pendingJoin(p, lobbyId -> {
            if (!p.isOnline() || plugin.games().get(p) != null) return;
            if (lobbyId != null) {
                plugin.games().joinRequested(p, lobbyId);
                return;
            }
            Game partyGame = partyGame(p);
            if (partyGame != null && partyGame.joinable()) plugin.games().join(p, partyGame);
            else plugin.games().quickJoin(p);
        });
    }

    private Game partyGame(Player p) {
        String party = plugin.lobbyBridge().party(p.getUniqueId());
        if (party == null) return null;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o == p || !party.equals(plugin.lobbyBridge().party(o.getUniqueId()))) continue;
            Game g = plugin.games().get(o);
            if (g != null) return g;
        }
        return null;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.lobbyBridge().onQuit(e.getPlayer());
        plugin.proxy().forget(e.getPlayer().getUniqueId());
    }

    public void updateTab(Player p) {
        plugin.ranks().applyAll();
    }

    /** MOTD mit Status – praktisch für Server-Selector auf dem Proxy. */
    @EventHandler
    public void onPing(PaperServerListPingEvent e) {
        if (!plugin.getConfig().getBoolean("motd.enabled", true) || de.crafterteam.zombies.util.TurnierHook.shared()) return;
        int open = 0, running = 0;
        for (Game g : plugin.games().all()) {
            if (g.joinable()) open++;
            else running++;
        }
        e.motd(Msg.mm(Msg.LOGO + " <dim>· <mut>" + open + " offen <dim>· <mut>" + running + " laufend"));
    }
}
