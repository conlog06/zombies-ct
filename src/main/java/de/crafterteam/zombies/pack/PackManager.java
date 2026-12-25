package de.crafterteam.zombies.pack;

import com.sun.net.httpserver.HttpServer;
import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.util.Msg;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * Zombies-Ressourcenpaket (Waffen-Modelle, Mob-Skins, Icons). Wird ZUSÄTZLICH zum Netzwerk-Pack
 * (LobbySystem/BungeeSystem) geschickt – eigene Pack-ID, ersetzt nichts.
 * Ohne externe URL hostet das Plugin die ZIP selbst über HTTP (wie das LobbySystem).
 */
public final class PackManager implements Listener {

    public static final UUID PACK_ID = UUID.nameUUIDFromBytes("crafterteam-zombies-pack".getBytes());

    private final ZombiesPlugin plugin;
    private final Set<UUID> loaded = ConcurrentHashMap.newKeySet();
    private HttpServer server;
    private volatile byte[] bytes;
    private volatile String sha1 = "";
    private volatile URI uri;
    private boolean enabled, required;

    public PackManager(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean loaded(Player p) {
        return loaded.contains(p.getUniqueId()) || de.crafterteam.zombies.util.TurnierHook.sharedPack(p);
    }

    public void start() {
        stop();
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("resourcepack");
        enabled = c != null && c.getBoolean("enabled", true);
        if (!enabled) return;
        required = c.getBoolean("required", false);
        try {
            String url = c.getString("url", "").trim();
            if (!url.isEmpty()) {
                uri = URI.create(url);
                sha1 = c.getString("sha1", "").trim().toLowerCase();
                return;
            }
            Path file = plugin.getDataFolder().toPath().resolve("resourcepack").resolve("ZombiesPack.zip");
            Files.createDirectories(file.getParent());
            if (!Files.exists(file) || c.getBoolean("overwrite-on-update", true)) {
                try (InputStream in = plugin.getResource("pack/ZombiesPack.zip")) {
                    if (in != null) Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            bytes = Files.readAllBytes(file);
            sha1 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
            String host = c.getString("self-host.public-host", "");
            if (host == null || host.isBlank()) host = Bukkit.getIp();
            if (host == null || host.isBlank()) {
                plugin.getLogger().warning("Ressourcenpaket: Bitte 'resourcepack.self-host.public-host' (IP/Domain) eintragen!");
                return;
            }
            int port = c.getInt("self-host.port", 8164);
            server = HttpServer.create(new InetSocketAddress(port), 0);
            server.createContext("/", ex -> {
                byte[] data = bytes;
                ex.getResponseHeaders().add("Content-Type", "application/zip");
                ex.sendResponseHeaders(200, data.length);
                try (OutputStream out = ex.getResponseBody()) {
                    out.write(data);
                }
            });
            server.setExecutor(Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "Zombies-Pack-HTTP");
                t.setDaemon(true);
                return t;
            }));
            server.start();
            uri = URI.create("http://" + host + ":" + port + "/ZombiesPack.zip?v=" + sha1.substring(0, 10));
            plugin.getLogger().info("Zombies-Ressourcenpaket wird gehostet: " + uri);
        } catch (Exception e) {
            plugin.getLogger().warning("Ressourcenpaket konnte nicht gestartet werden: " + e.getMessage());
        }
    }

    public void stop() {
        if (server != null) server.stop(0);
        server = null;
    }

    /** Beim Join (kurz verzögert, damit das Netzwerk-Pack zuerst kommt). */
    public void send(Player p) {
        // gemeinsamer Server: das Turnier-Plugin liefert ein Paket für alle Spielmodi aus
        if (!enabled || uri == null || loaded.contains(p.getUniqueId()) || de.crafterteam.zombies.util.TurnierHook.sharedPack()) return;
        try {
            // ohne gültigen SHA-1 (externe URL ohne Hash) lädt der Client das Pack jedes Mal neu
            ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(PACK_ID, uri, sha1.matches("[0-9a-f]{40}") ? sha1 : "");
            p.sendResourcePacks(ResourcePackRequest.resourcePackRequest().packs(info).replace(false).required(required)
                    .prompt(Msg.mm(plugin.getConfig().getString("resourcepack.prompt",
                            "<pri>Zombies</pri> <mut>– eigene Waffen & Gegner-Skins. Bitte annehmen!")))
                    .build());
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Ressourcenpaket konnte nicht gesendet werden: " + e.getMessage());
        }
    }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent e) {
        if (e.getID() != null && !PACK_ID.equals(e.getID())) return;
        switch (e.getStatus()) {
            case SUCCESSFULLY_LOADED -> loaded.add(e.getPlayer().getUniqueId());
            case DECLINED, FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD, DISCARDED -> {
                loaded.remove(e.getPlayer().getUniqueId());
                if (required && e.getStatus() == PlayerResourcePackStatusEvent.Status.DECLINED)
                    e.getPlayer().kick(Msg.mm("<bad>Bitte nimm das Zombies-Ressourcenpaket an."));
            }
            default -> {
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        loaded.remove(e.getPlayer().getUniqueId());
    }
}
