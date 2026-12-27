package de.crafterteam.zombies.network;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.game.Game;
import de.crafterteam.zombies.game.ZPlayer;
import de.crafterteam.zombies.stats.Stats;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Brücke zum LobbySystem (gleiche MySQL-Datenbank wie LobbySystem/MissileWars/BungeeSystem):
 * <ul>
 *   <li>ls_servers – Heartbeat: Spielerzahl & Status für Navigator / Lobby-Switcher</li>
 *   <li>ls_game_lobbies – jede Map/Partie als eigene „Lobby“ in der Lobby-Auswahl (Navigator-Aktion lobbies:zombies:Zombies)</li>
 *   <li>ls_game_joins – Beitrittswunsch aus der Lobby → Spieler landet direkt in der gewählten Partie</li>
 *   <li>ls_players – gemeinsame Coins (Belohnung am Rundenende) & Online-Status für das Freundesystem</li>
 *   <li>ls_game_stats – Bestenlisten & Profil im LobbySystem (game = "zombies")</li>
 *   <li>ls_party_members – Proxy-Party (BungeeSystem): Party-Mitglieder landen in derselben Partie</li>
 * </ul>
 */
public final class LobbyBridge {

    public static final String GAME = "zombies";

    private final ZombiesPlugin plugin;
    private final ExecutorService db = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Zombies-LobbyBridge");
        t.setDaemon(true);
        return t;
    });
    private final Map<UUID, String> parties = new ConcurrentHashMap<>();
    private Connection connection;
    private String url, user, password, serverName;
    private volatile boolean enabled, coinsTable, partyTable;
    private String lastLobbies = "";
    private long lastFull, lastTouch;
    private int heartbeatTask = -1, lobbiesTask = -1;

    public LobbyBridge(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean enabled() {
        return enabled;
    }

    public String serverName() {
        return serverName;
    }

    /** Echten Servernamen vom Proxy (BungeeSystem HELLO) übernehmen. */
    public void serverName(String name) {
        if (name == null || name.isBlank() || name.equals(serverName)) return;
        plugin.getLogger().info("Servername vom Proxy übernommen: " + name);
        String old = serverName;
        serverName = name;
        if (enabled) run(con -> exec(con, "delete from ls_game_lobbies where server = ?", old));
        lastLobbies = "";
    }

    public String databaseId() {
        var m = plugin.getConfig().getConfigurationSection("lobbysystem.mysql");
        return m == null ? "" : m.getString("host", "localhost") + ":" + m.getInt("port", 3306) + "/" + m.getString("database", "lobby");
    }

    public void start() {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("lobbysystem");
        serverName = c == null ? "Zombies-1" : c.getString("server-name", "Zombies-1");
        enabled = c != null && c.getBoolean("enabled", false);
        if (!enabled) return;
        ConfigurationSection m = c.getConfigurationSection("mysql");
        if (m == null) m = c.createSection("mysql");
        String props = m.getString("properties", "useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=utf8");
        url = "jdbc:mysql://" + m.getString("host", "localhost") + ":" + m.getInt("port", 3306) + "/"
                + m.getString("database", "lobby") + (props == null || props.isBlank() ? "?connectTimeout=5000" : "?" + props + (props.contains("connectTimeout") ? "" : "&connectTimeout=5000"));
        user = m.getString("user", "root");
        password = m.getString("password", "");
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException ignored) {
        }
        run(con -> {
            try (Statement st = con.createStatement()) {
                st.executeUpdate("create table if not exists ls_servers (name varchar(64) not null primary key, "
                        + "online int not null default 0, max_players int not null default 0, updated bigint not null default 0)");
                st.executeUpdate("create table if not exists ls_game_stats (uuid varchar(36) not null, game varchar(32) not null, "
                        + "name varchar(16) not null, wins int not null default 0, kills int not null default 0, "
                        + "deaths int not null default 0, games int not null default 0, level int not null default 0, "
                        + "updated bigint not null default 0, primary key (uuid, game))");
                st.executeUpdate("create table if not exists ls_game_lobbies (server varchar(64) not null, game varchar(32) not null, "
                        + "lobby_id int not null, map varchar(64) not null, state varchar(16) not null, players int not null default 0, "
                        + "max_players int not null default 0, updated bigint not null default 0, primary key (server, game, lobby_id))");
                st.executeUpdate("create table if not exists ls_game_joins (uuid varchar(36) not null primary key, server varchar(64) not null, "
                        + "game varchar(32) not null, lobby_id int not null, created bigint not null)");
            }
            addColumn(con, "ls_servers", "state", "varchar(32) not null default ''");
            addColumn(con, "ls_servers", "game", "varchar(32) not null default ''");
            coinsTable = tableExists(con, "ls_players");
            partyTable = tableExists(con, "ls_party_members");
            if (coinsTable) addColumn(con, "ls_players", "online_server", "varchar(64) not null default ''");
            else plugin.getLogger().warning("LobbySystem-Tabelle ls_players fehlt – Coins & Online-Status erst, wenn das LobbySystem einmal mit dieser DB lief.");
            plugin.getLogger().info("LobbySystem-Integration aktiv (Server: " + serverName + ").");
        });
        heartbeatTask = Bukkit.getScheduler().runTaskTimer(plugin, this::heartbeat, 40L, 200L).getTaskId();
        lobbiesTask = Bukkit.getScheduler().runTaskTimer(plugin, this::publishLobbies, 60L, 40L).getTaskId();
    }

    public void stop() {
        if (!enabled) return;
        if (heartbeatTask != -1) Bukkit.getScheduler().cancelTask(heartbeatTask);
        if (lobbiesTask != -1) Bukkit.getScheduler().cancelTask(lobbiesTask);
        String name = serverName;
        run(con -> {
            exec(con, "delete from ls_game_lobbies where server = ?", name);
            exec(con, "update ls_servers set online = 0, updated = 0 where name = ?", name);
            if (coinsTable) exec(con, "update ls_players set online_server = '' where online_server = ?", name);
        });
        db.shutdown();
        try {
            db.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        try {
            if (connection != null) connection.close();
        } catch (SQLException ignored) {
        }
    }

    // ── Lobby-Auswahl ────────────────────────────────────────────────

    private static String state(Game g) {
        return switch (g.state()) {
            case WAITING -> "WAITING";
            case COUNTDOWN -> "COUNTDOWN";
            case RUNNING -> "INGAME";
            case ENDING -> "ENDING";
        };
    }

    private void publishLobbies() {
        List<Object[]> rows = new ArrayList<>();
        for (Game g : plugin.games().all()) {
            String label = g.map.display + " (" + g.theme.name + (g.state() == Game.State.RUNNING ? ", Runde " + g.round() : "") + ")";
            rows.add(new Object[]{g.id, label.length() > 64 ? label.substring(0, 64) : label, state(g), g.playerCount(), g.maxPlayers()});
        }
        String srv = serverName;
        long now = System.currentTimeMillis();
        StringBuilder sig = new StringBuilder();
        for (Object[] r : rows) sig.append(Arrays.toString(r)).append(';');
        String signature = sig.toString();
        if (signature.equals(lastLobbies) && now - lastFull < 60_000L) {
            if (now - lastTouch >= 6000L) {
                lastTouch = now;
                run(con -> exec(con, "update ls_game_lobbies set updated = ? where server = ? and game = ?", now, srv, GAME));
            }
            return;
        }
        lastLobbies = signature;
        lastFull = lastTouch = now;
        run(con -> {
            exec(con, "delete from ls_game_lobbies where server = ? and game = ?", srv, GAME);
            for (Object[] r : rows)
                exec(con, "insert into ls_game_lobbies (server, game, lobby_id, map, state, players, max_players, updated) values (?, ?, ?, ?, ?, ?, ?, ?)",
                        srv, GAME, r[0], r[1], r[2], r[3], r[4], now);
        });
    }

    /** Beitrittswunsch aus der Lobby (max. 60 s alt). Callback im Main-Thread: null = keiner, sonst Partie-ID. */
    public void pendingJoin(Player p, Consumer<Integer> then) {
        if (!enabled) {
            then.accept(null);
            return;
        }
        String id = p.getUniqueId().toString();
        boolean[] done = {false};
        run(con -> {
            Integer lobby = null;
            try (PreparedStatement ps = con.prepareStatement("select lobby_id from ls_game_joins where uuid = ? and game = ? and created > ?")) {
                ps.setString(1, id);
                ps.setString(2, GAME);
                ps.setLong(3, System.currentTimeMillis() - 60_000L);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) lobby = rs.getInt(1);
                }
            }
            exec(con, "delete from ls_game_joins where uuid = ? and game = ?", id, GAME);
            Integer result = lobby;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (done[0]) return;
                done[0] = true;
                then.accept(result);
            });
        });
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (done[0]) return;
            done[0] = true;
            then.accept(null);
        }, 40L);
    }

    // ── Heartbeat ────────────────────────────────────────────────────

    private void heartbeat() {
        int online = Bukkit.getOnlinePlayers().size();
        int max = 0;
        boolean waiting = false, running = false;
        for (Game g : plugin.games().all()) {
            max += g.maxPlayers();
            if (g.joinable()) waiting = true;
            else running = true;
        }
        if (max == 0) max = Bukkit.getMaxPlayers();
        String state = waiting ? "WAITING" : running ? "INGAME" : "WAITING";
        String name = serverName;
        int maxPlayers = max;
        run(con -> exec(con, "insert into ls_servers (name, online, max_players, updated, state, game) values (?, ?, ?, ?, ?, ?) "
                        + "on duplicate key update online = values(online), max_players = values(max_players), "
                        + "updated = values(updated), state = values(state), game = values(game)",
                name, online, maxPlayers, System.currentTimeMillis(), state, GAME));
        // Partys der Wartenden auffrischen
        List<UUID> ids = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) ids.add(p.getUniqueId());
        refreshParties(ids);
    }

    // ── Join / Quit ──────────────────────────────────────────────────

    public void onJoin(Player p) {
        if (!enabled) return;
        UUID id = p.getUniqueId();
        String name = p.getName();
        refreshParties(List.of(id));
        String srv = serverName;
        run(con -> {
            if (!coinsTable) return;
            ensurePlayer(con, id, name);
            exec(con, "update ls_players set online_server = ?, last_seen = ?, name = ? where uuid = ?", srv, System.currentTimeMillis(), name, id.toString());
        });
    }

    public void onQuit(Player p) {
        if (!enabled) return;
        UUID id = p.getUniqueId();
        parties.remove(id);
        String srv = serverName;
        run(con -> {
            if (coinsTable) exec(con, "update ls_players set online_server = '', last_seen = ? where uuid = ? and online_server = ?",
                    System.currentTimeMillis(), id.toString(), srv);
        });
    }

    public String party(UUID id) {
        return parties.get(id);
    }

    public void refreshParties(Collection<UUID> ids) {
        if (!enabled || !partyTable || ids.isEmpty()) return;
        List<UUID> list = new ArrayList<>(ids);
        run(con -> {
            Map<UUID, String> found = new HashMap<>();
            String in = String.join(",", Collections.nCopies(list.size(), "?"));
            try (PreparedStatement ps = con.prepareStatement("select uuid, party_id from ls_party_members where uuid in (" + in + ")")) {
                for (int i = 0; i < list.size(); i++) ps.setString(i + 1, list.get(i).toString());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) found.put(UUID.fromString(rs.getString(1)), rs.getString(2));
                }
            }
            for (UUID u : list) {
                String party = found.get(u);
                if (party == null) parties.remove(u);
                else parties.put(u, party);
            }
        });
    }

    // ── Coins & Stats ────────────────────────────────────────────────

    /** Coins für eine beendete Partie gutschreiben (gemeinsames Lobby-Guthaben). @return Coins */
    public int reward(ZPlayer z, int round, boolean win) {
        ConfigurationSection r = plugin.getConfig().getConfigurationSection("rewards");
        if (r == null) return 0;
        int coins = r.getInt("coins-per-round", 5) * round + r.getInt("coins-per-kill", 0) * z.kills / 10 + (win ? r.getInt("coins-win", 250) : 0);
        Player p = z.player();
        if (p != null && p.hasPermission("zombies.vip")) coins = (int) Math.round(coins * r.getDouble("vip-multiplier", 1.5));
        if (coins <= 0 || !enabled) return 0;
        int amount = coins;
        UUID id = z.id;
        String name = z.name;
        run(con -> {
            if (!coinsTable) return;
            ensurePlayer(con, id, name);
            exec(con, "update ls_players set coins = coins + ? where uuid = ?", (long) amount, id.toString());
        });
        return coins;
    }

    /** Coins gutschreiben (z. B. Level-Aufstieg). */
    public void addCoins(UUID id, String name, int amount) {
        if (amount <= 0 || !enabled) return;
        run(con -> {
            if (!coinsTable) return;
            ensurePlayer(con, id, name);
            exec(con, "update ls_players set coins = coins + ? where uuid = ?", (long) amount, id.toString());
        });
    }

    /** Coins abziehen, nur wenn genug da sind (atomar). Ergebnis: true = bezahlt. */
    public java.util.concurrent.CompletableFuture<Boolean> spend(UUID id, long amount) {
        java.util.concurrent.CompletableFuture<Boolean> f = new java.util.concurrent.CompletableFuture<>();
        if (!enabled || db.isShutdown() || !coinsTable) {
            f.complete(false);
            return f;
        }
        db.execute(() -> {
            try (PreparedStatement ps = conn().prepareStatement("update ls_players set coins = coins - ? where uuid = ? and coins >= ?")) {
                ps.setLong(1, amount);
                ps.setString(2, id.toString());
                ps.setLong(3, amount);
                f.complete(ps.executeUpdate() > 0);
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "LobbySystem-Integration (Coins): " + e.getMessage());
                f.complete(false);
            }
        });
        return f;
    }

    /** Aktueller Coin-Stand (-1 = unbekannt). */
    public java.util.concurrent.CompletableFuture<Long> coins(UUID id) {
        java.util.concurrent.CompletableFuture<Long> f = new java.util.concurrent.CompletableFuture<>();
        if (!enabled || db.isShutdown() || !coinsTable) {
            f.complete(-1L);
            return f;
        }
        db.execute(() -> {
            try (PreparedStatement ps = conn().prepareStatement("select coins from ls_players where uuid = ?")) {
                ps.setString(1, id.toString());
                try (java.sql.ResultSet rs = ps.executeQuery()) {
                    f.complete(rs.next() ? rs.getLong(1) : 0L);
                }
            } catch (SQLException e) {
                f.complete(-1L);
            }
        });
        return f;
    }

    public void pushStats(Collection<ZPlayer> players) {
        if (!enabled || players.isEmpty()) return;
        List<Object[]> rows = new ArrayList<>();
        for (ZPlayer z : players) {
            Stats.Entry e = plugin.stats().get(z.id);
            rows.add(new Object[]{z.id.toString(), z.name, e.wins, e.kills, e.deaths, e.games, e.bestRound});
        }
        run(con -> {
            try (PreparedStatement ps = con.prepareStatement(
                    "insert into ls_game_stats (uuid, game, name, wins, kills, deaths, games, level, updated) values (?, ?, ?, ?, ?, ?, ?, ?, ?) "
                            + "on duplicate key update name = values(name), wins = values(wins), kills = values(kills), deaths = values(deaths), "
                            + "games = values(games), level = values(level), updated = values(updated)")) {
                long now = System.currentTimeMillis();
                for (Object[] r : rows) {
                    ps.setString(1, (String) r[0]);
                    ps.setString(2, GAME);
                    String n = (String) r[1];
                    ps.setString(3, n.length() > 16 ? n.substring(0, 16) : n);
                    for (int i = 2; i <= 6; i++) ps.setInt(i + 2, (Integer) r[i]);
                    ps.setLong(9, now);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        });
    }

    private void ensurePlayer(Connection con, UUID id, String name) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement("select 1 from ls_players where uuid = ?")) {
            ps.setString(1, id.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return;
            }
        }
        exec(con, "insert into ls_players (uuid, name, settings, selected, owned) values (?, ?, '', '', '')", id.toString(), name == null ? "?" : name);
    }

    // ── DB-Helfer ────────────────────────────────────────────────────

    @FunctionalInterface
    private interface Task {
        void run(Connection con) throws SQLException;
    }

    private void run(Task task) {
        if (!enabled || db.isShutdown()) return;
        db.execute(() -> {
            try {
                task.run(conn());
            } catch (SQLException | RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "LobbySystem-Integration: " + e.getMessage());
            }
        });
    }

    private Connection conn() throws SQLException {
        if (connection == null || connection.isClosed() || !connection.isValid(2)) {
            if (connection != null) try {
                connection.close();   // kaputte Verbindung freigeben, sonst sammeln sie sich an
            } catch (SQLException ignored) {
            }
            connection = DriverManager.getConnection(url, user, password);
        }
        return connection;
    }

    private static void exec(Connection con, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            ps.executeUpdate();
        }
    }

    private static boolean tableExists(Connection con, String table) throws SQLException {
        try (ResultSet rs = con.getMetaData().getTables(con.getCatalog(), null, table, null)) {
            return rs.next();
        }
    }

    private static void addColumn(Connection con, String table, String column, String def) throws SQLException {
        if (!tableExists(con, table)) return;
        try (ResultSet rs = con.getMetaData().getColumns(con.getCatalog(), null, table, column)) {
            if (rs.next()) return;
        }
        try (Statement st = con.createStatement()) {
            st.executeUpdate("alter table " + table + " add column " + column + " " + def);
        }
    }
}
