package de.crafterteam.zombies;

import de.crafterteam.zombies.command.ZombiesCommand;
import de.crafterteam.zombies.content.Content;
import de.crafterteam.zombies.game.Combat;
import de.crafterteam.zombies.game.GameListener;
import de.crafterteam.zombies.game.GameManager;
import de.crafterteam.zombies.game.Menus;
import de.crafterteam.zombies.map.MapManager;
import de.crafterteam.zombies.map.SetupCommand;
import de.crafterteam.zombies.network.LobbyBridge;
import de.crafterteam.zombies.network.Network;
import de.crafterteam.zombies.network.ProxyBridge;
import de.crafterteam.zombies.pack.PackManager;
import de.crafterteam.zombies.rank.Ranks;
import de.crafterteam.zombies.stats.Stats;
import de.crafterteam.zombies.util.Items;
import de.crafterteam.zombies.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Zombies für CrafterTeam (Paper 26.3) – Runden-Überleben im Team, eigene Waffen & Gegner-Skins,
 * gekoppelt an LobbySystem (Coins, Stats, Lobby-Auswahl) und BungeeSystem (Servername, Clantag, Party).
 */
public final class ZombiesPlugin extends JavaPlugin {

    private NamespacedKey gameKey, mobKey;
    private Content content;
    private MapManager maps;
    private GameManager games;
    private Combat combat;
    private Menus menus;
    private Stats stats;
    private PackManager pack;
    private LobbyBridge lobbyBridge;
    private ProxyBridge proxy;
    private Network network;
    private Ranks ranks;
    private de.crafterteam.zombies.cosmetic.Cosmetics cosmetics;
    private de.crafterteam.zombies.progress.Progress progress;
    private de.crafterteam.zombies.web.StatsWeb web;
    private de.crafterteam.zombies.map.Editor editor;
    private SetupCommand setup;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        saveConfig();
        // gemeinsamer Server: MySQL-Zugangsdaten aus der Turnier-Config übernehmen (nach dem Speichern – nur im Arbeitsspeicher)
        de.crafterteam.zombies.util.TurnierHook.mysql(getConfig(), "lobbysystem.mysql");
        Items.init(this);
        gameKey = new NamespacedKey(this, "game");
        mobKey = new NamespacedKey(this, "mob");
        String prefix = getConfig().getString("messages.prefix", "");
        if (prefix != null && !prefix.isBlank()) Msg.prefix = prefix;

        content = new Content(this);
        content.load();
        maps = new MapManager(this);
        maps.load();
        stats = new Stats(this);
        combat = new Combat(this);
        menus = new Menus(this);
        pack = new PackManager(this);
        pack.start();
        web = new de.crafterteam.zombies.web.StatsWeb(this);
        web.start();
        lobbyBridge = new LobbyBridge(this);
        lobbyBridge.start();
        proxy = new ProxyBridge(this);
        proxy.start();
        network = new Network(this);
        network.init();
        games = new GameManager(this);
        ranks = new Ranks(this);
        cosmetics = new de.crafterteam.zombies.cosmetic.Cosmetics(this);
        progress = new de.crafterteam.zombies.progress.Progress(this);

        var pm = getServer().getPluginManager();
        pm.registerEvents(new GameListener(this), this);
        pm.registerEvents(menus, this);
        pm.registerEvents(pack, this);
        pm.registerEvents(network, this);
        pm.registerEvents(ranks, this);
        pm.registerEvents(new de.crafterteam.zombies.rank.ChatListener(this), this);
        setup = new SetupCommand(this);
        pm.registerEvents(setup, this);
        editor = new de.crafterteam.zombies.map.Editor(this);
        pm.registerEvents(editor, this);
        ZombiesCommand zc = new ZombiesCommand(this);
        register("zombies", zc);
        // Kurzbefehle ohne /zb – Aliase aus der config: commands.direct: false schaltet sie ab
        // (auf dem gemeinsamen Server mit dem Turnier-Plugin bleiben sie aus – /join, /leave, /stats gehören dort allen)
        if (getConfig().getBoolean("commands.direct", true) && !de.crafterteam.zombies.util.TurnierHook.shared())
            for (String c : java.util.List.of("stats", "maps", "leave", "spectate", "solo", "kosmetik", "rang", "join", "folgen", "rekorde", "erfolge", "aufgaben", "prestige", "woche", "saison")) register(c, zc);
        register("zsetup", setup);

        // Welten sind evtl. erst nach dem Start geladen → Partien einen Tick später anlegen
        Bukkit.getScheduler().runTask(this, () -> {
            cleanupLeftovers();
            ranks.start();
            games.load();
            if (network.serverMode()) for (Player p : Bukkit.getOnlinePlayers()) games.quickJoin(p);
            Bukkit.getScheduler().runTaskTimer(this, games::refreshVisibility, 40L, 40L);
        });
        getLogger().info("Zombies " + getPluginMeta().getVersion() + " aktiviert." + (de.crafterteam.zombies.util.TurnierHook.shared() ? " Gemeinsamer Server mit dem Turnier-Plugin erkannt." : ""));
    }

    private void register(String name, Object executor) {
        PluginCommand c = getCommand(name);
        if (c == null) return;
        c.setExecutor((org.bukkit.command.CommandExecutor) executor);
        if (executor instanceof org.bukkit.command.TabCompleter t) c.setTabCompleter(t);
    }

    /** Hologramme/Gegner einer abgestürzten Sitzung entfernen. */
    private void cleanupLeftovers() {
        for (var w : Bukkit.getWorlds())
            for (Entity e : w.getEntities())
                if (!(e instanceof Player) && e.getPersistentDataContainer().has(gameKey, PersistentDataType.INTEGER)) e.remove();
    }

    @Override
    public void onDisable() {
        if (web != null) web.stop();
        if (games != null) games.shutdown();
        if (stats != null) stats.save();
        if (lobbyBridge != null) lobbyBridge.stop();
        if (pack != null) pack.stop();
    }

    public void reloadAll() {
        reloadConfig();
        ranks.load();
        games.shutdown();
        content.load();
        maps.load();
        pack.start();
        web.start();
        games.load();
    }

    public NamespacedKey gameKey() {
        return gameKey;
    }

    public NamespacedKey mobKey() {
        return mobKey;
    }

    public Content content() {
        return content;
    }

    public MapManager maps() {
        return maps;
    }

    public GameManager games() {
        return games;
    }

    public Combat combat() {
        return combat;
    }

    public Menus menus() {
        return menus;
    }

    public Stats stats() {
        return stats;
    }

    public PackManager pack() {
        return pack;
    }

    public LobbyBridge lobbyBridge() {
        return lobbyBridge;
    }

    public ProxyBridge proxy() {
        return proxy;
    }

    public Ranks ranks() {
        return ranks;
    }

    public SetupCommand setup() {
        return setup;
    }

    public de.crafterteam.zombies.map.Editor editor() {
        return editor;
    }

    public de.crafterteam.zombies.progress.Progress progress() {
        return progress;
    }

    public de.crafterteam.zombies.cosmetic.Cosmetics cosmetics() {
        return cosmetics;
    }

    public Network network() {
        return network;
    }
}
