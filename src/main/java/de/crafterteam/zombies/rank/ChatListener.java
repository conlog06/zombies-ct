package de.crafterteam.zombies.rank;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.util.Msg;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Eigenes Chat-Format mit Rang & Farbcodes (&amp;c &amp;l &amp;#ff8800) – nur nötig, wenn der Proxy (BungeeSystem)
 * diesen Server in chat.format.ignored-servers ausnimmt. Farbcodes: Permission zombies.chat.color
 * (Ränge mit „Farbiger Chat“ im LobbySystem haben meist lobbysystem.chat.color – wird auch akzeptiert).
 */
public final class ChatListener implements Listener {

    private final ZombiesPlugin plugin;

    public ChatListener(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        if (!plugin.getConfig().getBoolean("chat.enabled", true)) return;
        var p = e.getPlayer();
        if (plugin.getConfig().getBoolean("chat.per-game", true)) {
            // Chat pro Map: nur Mitspieler & Zuschauer derselben Partie (Konsole sieht alles)
            try {
                e.viewers().removeIf(v -> v instanceof org.bukkit.entity.Player o && !o.equals(p) && !plugin.games().sameGroup(p, o));
            } catch (RuntimeException ignored) {
                // Partie-Daten ändern sich gerade – dann eben an alle
            }
        }
        // gemeinsamer Server: Chat außerhalb der Partien gehört dem Server
        if (de.crafterteam.zombies.util.TurnierHook.shared() && plugin.games().get(p) == null && plugin.games().spectating(p) == null) return;
        String raw = Msg.plain(e.message());
        boolean colors = p.hasPermission("zombies.chat.color") || p.hasPermission("lobbysystem.chat.color") || p.hasPermission("bungeesystem.chat.color");
        Component msg = colors ? Msg.mm(Msg.legacy(Msg.esc(raw))) : Component.text(raw);
        Component name = plugin.ranks().display(p).append(plugin.ranks().suffix(p));
        String format = plugin.getConfig().getString("chat.format", "{name} <dark_gray>»</dark_gray> <gray>{message}");
        int ni = format.indexOf("{name}"), mi = format.indexOf("{message}");
        e.renderer((source, displayName, message, viewer) -> {
            if (ni < 0 || mi < 0 || mi < ni) return name.append(Msg.mm(" <dark_gray>» <gray>")).append(msg);
            Component before = Msg.mm(format.substring(0, ni));
            Component middle = Msg.mm(format.substring(ni + 6, mi));
            Component after = Msg.mm(format.substring(mi + 9));
            return before.append(name).append(middle).append(msg).append(after);
        });
    }

    /** Eigene Join-/Quit-Nachrichten statt der Minecraft-Standardtexte (leer = keine). */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent e) {
        if (de.crafterteam.zombies.util.TurnierHook.shared()) return;
        e.joinMessage(null);
        String f = plugin.getConfig().getString("messages.join", "");
        if (f == null || f.isBlank()) return;
        var p = e.getPlayer();
        // kurz warten: Rang (LuckPerms/Permissions) ist dann sicher geladen
        org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            Component line = line(f, p);
            for (var o : org.bukkit.Bukkit.getOnlinePlayers()) o.sendMessage(line);
        }, 10L);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent e) {
        if (de.crafterteam.zombies.util.TurnierHook.shared()) return;
        e.quitMessage(null);
        String f = plugin.getConfig().getString("messages.quit", "");
        if (f == null || f.isBlank()) return;
        Component line = line(f, e.getPlayer());
        for (var o : org.bukkit.Bukkit.getOnlinePlayers()) if (!o.equals(e.getPlayer())) o.sendMessage(line);
    }

    private Component line(String f, org.bukkit.entity.Player p) {
        int i = f.indexOf("{player}");
        if (i < 0) return Msg.mm(f.replace("{name}", Msg.esc(p.getName())));
        return Msg.mm(f.substring(0, i)).append(plugin.ranks().display(p)).append(Msg.mm(f.substring(i + 8)));
    }
}
