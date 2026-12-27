package de.crafterteam.zombies.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.game.Game;
import de.crafterteam.zombies.stats.Stats;
import org.bukkit.Bukkit;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Executors;

/**
 * Kleine Statistik-Webseite: http://&lt;server&gt;:&lt;web.port&gt;/ (HTML) und /api/stats (JSON, z. B. für Discord-Bots).
 * Daten werden alle 30 s im Hauptthread eingesammelt, die Webseite liest nur den Zwischenstand.
 */
public final class StatsWeb {

    private final ZombiesPlugin plugin;
    private HttpServer server;
    private volatile String json = "{}";
    private volatile long lastRequest;
    private org.bukkit.scheduler.BukkitTask task;
    private java.util.concurrent.ExecutorService pool;

    public StatsWeb(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        var c = plugin.getConfig();
        if (!c.getBoolean("web.enabled", true)) return;
        int port = c.getInt("web.port", 8165);
        try {
            server = HttpServer.create(new InetSocketAddress(port), 0);
            server.createContext("/api/stats", ex -> {
                lastRequest = System.currentTimeMillis();
                send(ex, "application/json; charset=utf-8", json);
            });
            server.createContext("/", ex -> send(ex, "text/html; charset=utf-8", page()));
            pool = Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "Zombies-Web");
                t.setDaemon(true);
                return t;
            });
            server.setExecutor(pool);
            server.start();
            task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                // nur einsammeln, wenn jemand die Seite offen hat (oder noch nie)
                if (json.length() < 3 || System.currentTimeMillis() - lastRequest < 120_000L) refresh();
            }, 40L, 20L * 30);
            plugin.getLogger().info("Zombies-Statistik-Webseite läuft auf Port " + port);
        } catch (IOException ex) {
            plugin.getLogger().warning("Statistik-Webseite konnte nicht starten (Port " + port + "): " + ex.getMessage());
        }
    }

    public void stop() {
        if (task != null) task.cancel();
        task = null;
        if (server != null) server.stop(0);
        server = null;
        if (pool != null) pool.shutdownNow();
        pool = null;
    }

    private static void send(HttpExchange ex, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", type);
        ex.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream o = ex.getResponseBody()) {
            o.write(b);
        }
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '<' -> b.append("\\u003c");
                case '>' -> b.append("\\u003e");
                default -> {
                    if (ch < 0x20) b.append(String.format("\\u%04x", (int) ch));
                    else b.append(ch);
                }
            }
        }
        return b.toString();
    }

    /** Hauptthread: Zahlen einsammeln. */
    private void refresh() {
        Stats st = plugin.stats();
        StringBuilder b = new StringBuilder("{\"updated\":").append(System.currentTimeMillis()).append(",\"top\":[");
        List<Stats.Entry> top = st.top(plugin.getConfig().getInt("web.top", 25));
        for (int i = 0; i < top.size(); i++) {
            Stats.Entry e = top.get(i);
            if (i > 0) b.append(',');
            b.append("{\"name\":\"").append(esc(e.name)).append("\",\"bestRound\":").append(e.bestRound).append(",\"wins\":").append(e.wins)
                    .append(",\"kills\":").append(e.kills).append(",\"headshots\":").append(e.headshots).append(",\"revives\":").append(e.revives)
                    .append(",\"games\":").append(e.games).append(",\"level\":").append(e.level()).append(",\"mvps\":").append(e.mvps).append('}');
        }
        b.append("],\"maps\":[");
        boolean first = true;
        for (Game g : plugin.games().all()) {
            if (!first) b.append(',');
            first = false;
            b.append("{\"name\":\"").append(esc(g.map.display)).append("\",\"state\":\"").append(g.state()).append("\",\"players\":").append(g.playerCount())
                    .append(",\"round\":").append(g.round()).append(",\"records\":{");
            for (int r : new int[]{10, 20, 30}) {
                long t = st.recordTime(g.map.recordId(), r);
                b.append("\"r").append(r).append("\":{\"time\":").append(t).append(",\"team\":\"").append(esc(t > 0 ? st.recordTeam(g.map.recordId(), r) : "")).append("\"}")
                        .append(r < 30 ? "," : "");
            }
            String wk = "weekly." + Game.Weekly.weekKey() + "." + g.map.recordId();
            b.append("},\"weekly\":{\"round\":").append(st.recordTime(wk, 0)).append(",\"team\":\"").append(esc(st.recordTeam(wk, 0))).append("\"}}");
        }
        b.append("],\"weekly\":{\"name\":\"").append(esc(Game.Weekly.current().display)).append("\",\"desc\":\"").append(esc(Game.Weekly.current().desc)).append("\"}}");
        json = b.toString();
    }

    private String page() {
        String title = esc(plugin.getConfig().getString("web.title", "CrafterTeam Zombies"));
        return """
                <!doctype html><html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                <title>TITLE – Statistiken</title><style>
                :root{--bg:#0f1115;--card:#171a21;--line:#262b36;--txt:#e7e9ee;--mut:#8a93a6;--acc:#7cff9b;--gold:#ffcf5c}
                *{box-sizing:border-box}body{margin:0;font:15px/1.5 system-ui,Segoe UI,Roboto,sans-serif;background:var(--bg);color:var(--txt)}
                header{padding:28px 20px 8px;max-width:1100px;margin:auto}h1{margin:0;font-size:26px}h1 span{color:var(--acc)}
                .sub{color:var(--mut)}main{max-width:1100px;margin:auto;padding:12px 20px 40px;display:grid;gap:16px}
                .card{background:var(--card);border:1px solid var(--line);border-radius:12px;padding:16px}h2{margin:0 0 10px;font-size:17px}
                table{width:100%;border-collapse:collapse}th,td{padding:7px 8px;text-align:left;border-bottom:1px solid var(--line)}
                th{color:var(--mut);font-weight:600;font-size:13px}td.n{text-align:right;font-variant-numeric:tabular-nums}
                tr:nth-child(1) td:first-child{color:var(--gold)}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(240px,1fr));gap:12px}
                .pill{display:inline-block;padding:2px 8px;border-radius:99px;background:#222836;color:var(--mut);font-size:12px}
                </style></head><body><header><h1>🧟 <span>TITLE</span> – Statistiken</h1><div class="sub" id="upd">Lade …</div></header>
                <main><div class="card" id="week"></div><div class="grid" id="maps"></div>
                <div class="card"><h2>Bestenliste</h2><table><thead><tr><th>#</th><th>Spieler</th><th>Lvl</th><th>Beste Runde</th><th>Siege</th>
                <th>Kills</th><th>Kopfschüsse</th><th>Wiederbelebt</th><th>MVP</th><th>Partien</th></tr></thead><tbody id="top"></tbody></table></div></main>
                <script>
                const f=t=>t>0?Math.floor(t/60)+':'+String(t%60).padStart(2,'0'):'–';const e=s=>String(s).replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));
                async function load(){const d=await (await fetch('/api/stats')).json();
                document.getElementById('upd').textContent='Stand: '+new Date(d.updated||Date.now()).toLocaleString('de-DE');
                document.getElementById('week').innerHTML='<h2>🏆 Wochen-Challenge: '+e(d.weekly?.name||'')+'</h2><div class="sub">'+e(d.weekly?.desc||'')+'</div>';
                document.getElementById('maps').innerHTML=(d.maps||[]).map(m=>'<div class="card"><h2>'+e(m.name)+' <span class="pill">'+e(m.state)+(m.state==='RUNNING'?' · Runde '+m.round:'')+' · '+m.players+' Spieler</span></h2>'
                +['r10','r20','r30'].map(k=>'<div>Runde '+k.slice(1)+': <b>'+f(m.records[k].time)+'</b> <span class="sub">'+e(m.records[k].team)+'</span></div>').join('')
                +'<div>Woche: <b>'+(m.weekly.round||'–')+'</b> <span class="sub">'+e(m.weekly.team&&m.weekly.round?m.weekly.team:'')+'</span></div></div>').join('');
                document.getElementById('top').innerHTML=(d.top||[]).map((p,i)=>'<tr><td>'+(i+1)+'</td><td>'+e(p.name)+'</td><td class="n">'+p.level+'</td><td class="n">'+p.bestRound+'</td><td class="n">'+p.wins
                +'</td><td class="n">'+p.kills.toLocaleString('de-DE')+'</td><td class="n">'+p.headshots.toLocaleString('de-DE')+'</td><td class="n">'+p.revives+'</td><td class="n">'+p.mvps+'</td><td class="n">'+p.games+'</td></tr>').join('');}
                load();setInterval(load,30000);
                </script></body></html>
                """.replace("TITLE", title);
    }
}
