package de.crafterteam.zombies.network;

import de.crafterteam.zombies.ZombiesPlugin;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.jetbrains.annotations.NotNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Anbindung an das BungeeSystem (github.com/conlog06/bungeesystem-crafterteam), Kanal {@value #CHANNEL}.
 * <ul>
 *   <li>HELLO → echter Servername (für ls_servers / ls_game_lobbies) + Antwort SERVER_INFO</li>
 *   <li>CLANTAG → Clantag hinter dem Namen in der Tab-Liste</li>
 *   <li>ONLINETIME → netzwerkweite Onlinezeit (/zombies stats)</li>
 * </ul>
 * Ban, Mute, Report, Freunde, Party-Folgen & Chat laufen komplett über den Proxy.
 * Coins: Zombies hat kein eigenes Guthaben – Clan-Käufe bucht der Proxy direkt in ls_players.
 */
public final class ProxyBridge implements PluginMessageListener {

    public static final String CHANNEL = "crafterteam:bungee";

    private final ZombiesPlugin plugin;
    private final Map<UUID, String> clanTags = new ConcurrentHashMap<>();
    private final Map<UUID, Long> onlineTime = new ConcurrentHashMap<>();
    private volatile boolean active;

    public ProxyBridge(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        var m = plugin.getServer().getMessenger();
        m.registerOutgoingPluginChannel(plugin, CHANNEL);
        m.registerIncomingPluginChannel(plugin, CHANNEL, this);
    }

    public boolean active() {
        return active;
    }

    public String clanTag(UUID id) {
        return clanTags.get(id);
    }

    public long onlineTime(UUID id) {
        return onlineTime.getOrDefault(id, -1L);
    }

    public void forget(UUID id) {
        clanTags.remove(id);
        onlineTime.remove(id);
    }

    private void send(Player via, String type, Writer w) {
        if (via == null || !via.isOnline()) return;
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeUTF(type);
            w.write(out);
            via.sendPluginMessage(plugin, CHANNEL, bytes.toByteArray());
        } catch (IOException e) {
            plugin.getLogger().warning("BungeeSystem-Nachricht fehlgeschlagen: " + e.getMessage());
        }
    }

    @FunctionalInterface
    private interface Writer {
        void write(DataOutputStream out) throws IOException;
    }

    @Override
    public void onPluginMessageReceived(@NotNull String channel, @NotNull Player carrier, byte @NotNull [] message) {
        if (!CHANNEL.equals(channel)) return;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(message))) {
            String type = in.readUTF();
            switch (type) {
                case "HELLO" -> {
                    in.readInt();
                    in.readUTF();
                    if (in.available() > 0) in.readUTF();
                    String server = in.available() > 0 ? in.readUTF() : "";
                    if (!active) plugin.getLogger().info("BungeeSystem erkannt.");
                    active = true;
                    LobbyBridge lb = plugin.lobbyBridge();
                    if (plugin.getConfig().getBoolean("lobbysystem.server-name-from-proxy", true)) lb.serverName(server);
                    boolean mysql = lb.enabled();
                    send(carrier, "SERVER_INFO", out -> {
                        out.writeUTF("Zombies");
                        out.writeUTF(plugin.getPluginMeta().getVersion());
                        out.writeBoolean(false);   // kein eigenes Chat-Format → Proxy formatiert
                        out.writeUTF(mysql ? "mysql" : "aus (lobbysystem.enabled: false)");
                        out.writeUTF(mysql ? lb.databaseId() : "");
                        out.writeUTF(carrier.getUniqueId().toString());
                    });
                }
                case "CLANTAG" -> {
                    UUID id = UUID.fromString(in.readUTF());
                    String tag = in.readUTF();
                    if (tag.isEmpty()) clanTags.remove(id);
                    else clanTags.put(id, tag);
                    Player p = plugin.getServer().getPlayer(id);
                    if (p != null) plugin.network().updateTab(p);
                }
                case "ONLINETIME" -> onlineTime.put(UUID.fromString(in.readUTF()), in.readLong());
                case "PACK" -> {
                    UUID id = UUID.fromString(in.readUTF());
                    in.readUTF();
                    in.readUTF();
                    in.readBoolean();
                    in.readUTF();
                    if (in.available() > 0 && in.readBoolean()) plugin.ranks().networkPack(id, true);
                }
                default -> {
                    // PACK, COINS_* usw. betreffen Zombies nicht (Netzwerk-Pack schickt das BungeeSystem-Addon)
                }
            }
        } catch (IOException | IllegalArgumentException e) {
            plugin.getLogger().warning("Ungültige BungeeSystem-Nachricht: " + e.getMessage());
        }
    }
}
