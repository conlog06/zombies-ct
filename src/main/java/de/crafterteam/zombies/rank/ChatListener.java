package de.crafterteam.zombies.rank;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.util.Msg;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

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
}
