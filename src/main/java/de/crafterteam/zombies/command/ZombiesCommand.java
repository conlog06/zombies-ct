package de.crafterteam.zombies.command;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.game.Game;
import de.crafterteam.zombies.stats.Stats;
import de.crafterteam.zombies.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** /zombies join [map] | leave | list | start | stop | stats [spieler] */
public final class ZombiesCommand implements TabExecutor {

    private final ZombiesPlugin plugin;

    public ZombiesCommand(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender s, @NotNull Command cmd, @NotNull String label, String @NotNull [] a) {
        a = direct(cmd, a);
        String sub = a.length == 0 ? "help" : a[0].toLowerCase();
        Player p = s instanceof Player pl ? pl : null;
        switch (sub) {
            case "join" -> {
                if (p == null) return true;
                if (a.length > 1) {
                    Game g = plugin.games().byMap(a[1]);
                    if (g == null) Msg.send(p, "<bad>Map nicht gefunden.");
                    else plugin.games().join(p, g);
                } else plugin.games().quickJoin(p);
            }
            case "solo", "uebung", "übung" -> {
                if (p == null) return true;
                Game g = plugin.games().get(p);
                if (g == null) {
                    // Freie Map suchen (gewünschte oder erste leere)
                    for (Game x : plugin.games().all())
                        if (x.playerCount() == 0 && x.joinable() && (a.length < 2 || x.map.id.equalsIgnoreCase(a[1]))) {
                            g = x;
                            break;
                        }
                    if (g == null) {
                        Msg.send(p, "<bad>Gerade ist keine Map frei für eine Solo-Übung.");
                        return true;
                    }
                    plugin.games().join(p, g);
                }
                g.startSolo(p);
            }
            case "kosmetik", "cosmetics", "cosmetic" -> {
                if (p != null) plugin.menus().openCosmetics(p);
            }
            case "tp", "folgen", "follow" -> {
                if (p == null) return true;
                Game g = plugin.games().get(p);
                if (g == null) g = plugin.games().spectating(p);
                if (g == null) {
                    Msg.send(p, "<bad>Du bist in keiner Partie.");
                    return true;
                }
                if (a.length < 2) {
                    g.sendTeleportButtons(p);
                    return true;
                }
                boolean follow = a[0].equalsIgnoreCase("folgen") || a[0].equalsIgnoreCase("follow")
                        || (a.length > 2 && (a[2].equalsIgnoreCase("folgen") || a[2].equalsIgnoreCase("follow")));
                g.spectatorTeleport(p, a[1], follow);
            }
            case "erfolge", "achievements" -> {
                if (p == null) return true;
                java.util.UUID id = p.getUniqueId();
                String name = p.getName();
                if (a.length > 1) {
                    java.util.UUID o = plugin.stats().byName(a[1]);
                    if (o != null) {
                        id = o;
                        name = a[1];
                    }
                }
                plugin.menus().openAchievements(p, id, name);
            }
            case "aufgaben", "daily", "quests" -> {
                if (p == null) return true;
                var pr = plugin.progress();
                s.sendMessage(Msg.mm("<dim>────── <info><b>✔ Tagesaufgaben</b> <dim>(" + de.crafterteam.zombies.progress.Progress.today() + ") ──────"));
                for (var q : pr.daily(p.getUniqueId())) {
                    long have = Math.min(q.goal(), pr.dailyProgress(p.getUniqueId(), q));
                    boolean done = have >= q.goal();
                    s.sendMessage(Msg.mm(" " + (done ? "<ok>✔ <dim><st>" : "<mut>• <txt>") + String.format(q.text(), q.goal()) + (done ? "</st>" : "")
                            + " " + Msg.bar(have, q.goal(), 10, done ? "ok" : "info", "dim") + " <dim>" + have + "/" + q.goal() + " <acc>" + q.coins() + " Coins"));
                }
                s.sendMessage(Msg.mm(" <dim>Fortschritt zählt am Ende jeder Partie. Neue Aufgaben um Mitternacht."));
            }
            case "prestige" -> {
                if (p == null) return true;
                int need = plugin.getConfig().getInt("levels.prestige-level", 50);
                int lvl = plugin.stats().level(p.getUniqueId());
                if (lvl < need) {
                    Msg.send(p, "<bad>Prestige ab Level " + need + " <dim>(du bist Level " + lvl + ")");
                    return true;
                }
                if (a.length < 2 || !a[1].equalsIgnoreCase("bestätigen")) {
                    Msg.send(p, "<acc>★ Prestige: <mut>Dein Level wird auf 1 gesetzt, dafür bekommst du ein Prestige-Abzeichen ★ im Tab und <acc>"
                            + plugin.getConfig().getInt("levels.prestige-coins", 2500) + " Coins<mut>. "
                            + "<click:run_command:'/prestige bestätigen'><hover:show_text:'<mut>Prestige jetzt machen'><ok>[Bestätigen]</ok></hover></click>");
                    return true;
                }
                plugin.stats().doPrestige(p.getUniqueId());
                plugin.lobbyBridge().addCoins(p.getUniqueId(), p.getName(), plugin.getConfig().getInt("levels.prestige-coins", 2500));
                int pr = plugin.stats().prestige(p.getUniqueId());
                for (Player o : org.bukkit.Bukkit.getOnlinePlayers())
                    Msg.send(o, "<gold>★ " + Msg.esc(p.getName()) + " hat Prestige " + pr + " erreicht!");
                p.playSound(p.getLocation(), org.bukkit.Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 0.8f);
            }
            case "woche", "weekly", "challenge" -> {
                var w = Game.Weekly.current();
                s.sendMessage(Msg.mm("<dim>────── <acc><b>🏆 Wochen-Challenge</b> <dim>(" + Game.Weekly.weekKey() + ") ──────"));
                s.sendMessage(Msg.mm(" <txt><b>" + w.display + "</b> <dim>– <mut>" + w.desc));
                s.sendMessage(Msg.mm(" <mut>Aktivieren: <txt>Partie einstellen</txt> (Zombie-Kopf in der Wartelobby) · <acc>+50 % Coins"));
                for (Game g : plugin.games().all()) {
                    String key = "weekly." + Game.Weekly.weekKey() + "." + g.map.id;
                    long best = plugin.stats().recordTime(key, 0);
                    s.sendMessage(Msg.mm(" <txt>" + Msg.esc(g.map.display) + " <dim>· " + (best > 0 ? "<mut>Beste Runde <blood>" + best + " <dim>– "
                            + Msg.esc(plugin.stats().recordTeam(key, 0)) : "<dim>noch kein Eintrag")));
                }
            }
            case "saison", "season", "pass" -> {
                if (p == null) return true;
                var pr = plugin.progress();
                int tier = pr.tier(p.getUniqueId());
                long xp = pr.seasonXp(p.getUniqueId());
                long in = xp % pr.tierXp();
                s.sendMessage(Msg.mm("<dim>────── <light_purple><b>🎟 Saison " + de.crafterteam.zombies.progress.Progress.season() + "</b> <dim>──────"));
                s.sendMessage(Msg.mm(" <mut>Stufe <txt><b>" + tier + "</b><dim>/" + pr.maxTier() + " "
                        + (tier >= pr.maxTier() ? "<ok>✔ Abgeschlossen" : Msg.bar(in, pr.tierXp(), 14, "light_purple", "dim") + " <dim>" + in + "/" + pr.tierXp() + " XP")));
                StringBuilder b = new StringBuilder(" ");
                for (int t : new int[]{5, 10, 15, 20, 25, pr.maxTier()})
                    b.append(t <= tier ? "<ok>✔ " : "<dim>○ ").append(t).append(": <mut>").append(pr.reward(t)).append("<dim> · ");
                s.sendMessage(Msg.mm(b.toString()));
                s.sendMessage(Msg.mm(" <dim>XP aus jeder Partie zählt auch für die Saison. Jede Stufe gibt Coins, neue Saison am Monatsersten."));
            }
            case "admin" -> {
                if (!s.hasPermission("zombies.admin")) {
                    Msg.send(s, "<bad>Keine Rechte.");
                    return true;
                }
                if (p == null) return true;
                Game g = plugin.games().get(p);
                if (g == null) g = plugin.games().spectating(p);
                String act = a.length > 1 ? a[1].toLowerCase() : "";
                switch (act) {
                    case "god" -> {
                        boolean on = Game.GOD.add(p.getUniqueId()) || !Game.GOD.remove(p.getUniqueId());
                        Msg.send(p, on ? "<ok>God-Mode an." : "<mut>God-Mode aus.");
                    }
                    case "skip" -> {
                        if (g != null) g.adminSkip();
                    }
                    case "round" -> {
                        if (g != null && a.length > 2) g.adminRound(Integer.parseInt(a[2]));
                    }
                    case "power" -> {
                        if (g != null) g.adminPower();
                    }
                    case "spawn" -> {
                        if (g == null || a.length < 3) {
                            Msg.send(p, "<mut>/zb admin spawn <gegner> [anzahl]");
                            return true;
                        }
                        int n = a.length > 3 ? Integer.parseInt(a[3]) : 1;
                        Msg.send(p, "<ok>" + g.adminSpawn(a[2].toLowerCase(), p.getLocation(), n) + " gespawnt.");
                    }
                    case "debug" -> {
                        if (g == null) return true;
                        p.performCommand("zsetup select " + g.map.id);
                        p.performCommand("zsetup show");
                    }
                    default -> {
                        Msg.send(p, "<txt><b>Admin-Werkzeuge</b>");
                        s.sendMessage(Msg.mm(" <pri>/zb admin god <dim>– <mut>unverwundbar"));
                        s.sendMessage(Msg.mm(" <pri>/zb admin skip <dim>– <mut>Runde sofort beenden"));
                        s.sendMessage(Msg.mm(" <pri>/zb admin round <n> <dim>– <mut>zu Runde n springen"));
                        s.sendMessage(Msg.mm(" <pri>/zb admin spawn <gegner> [n] <dim>– <mut>Gegner beschwören"));
                        s.sendMessage(Msg.mm(" <pri>/zb admin power <dim>– <mut>Strom an"));
                        s.sendMessage(Msg.mm(" <pri>/zb admin debug <dim>– <mut>Fenster, Türen & Shops anzeigen (30 s)"));
                        s.sendMessage(Msg.mm(" <pri>/zsetup editor <dim>– <mut>Map-Editor-Werkzeuge"));
                    }
                }
            }
            case "rekorde", "records", "bestzeiten" -> {
                s.sendMessage(Msg.mm("<dim>────── <acc><b>🏁 Map-Rekorde</b> <dim>(Teamzeit bis Runde) ──────"));
                for (Game g : plugin.games().all()) {
                    StringBuilder b = new StringBuilder(" <txt><b>" + Msg.esc(g.map.display) + "</b>");
                    for (int r : new int[]{10, 20, 30}) {
                        long t = plugin.stats().recordTime(g.map.id, r);
                        b.append(" <dim>· <mut>R").append(r).append(" ");
                        if (t <= 0) b.append("<dim>–");
                        else b.append("<hover:show_text:'<mut>").append(Msg.esc(plugin.stats().recordTeam(g.map.id, r)).replace("'", ""))
                                .append("'><acc>").append(String.format("%d:%02d", t / 60, t % 60)).append("</hover>");
                    }
                    s.sendMessage(Msg.mm(b.toString()));
                }
            }
            case "maps", "karten", "auswahl" -> {
                if (p != null) plugin.menus().openMaps(p);
            }
            case "spectate", "zuschauen", "spec" -> {
                if (p == null) return true;
                Game g = a.length > 1 ? plugin.games().byMap(a[1]) : null;
                if (g == null) {
                    plugin.menus().openMaps(p);
                    return true;
                }
                if (g.joinable() && plugin.games().get(p) == null) Msg.send(p, "<mut>Tipp: In dieser Partie ist noch Platz – <pri>/zombies join " + g.map.id);
                plugin.games().spectate(p, g);
            }
            case "leave" -> {
                if (p == null) return true;
                if (plugin.games().get(p) == null && plugin.games().spectating(p) == null) {
                    Msg.send(p, "<bad>Du bist in keiner Partie.");
                    return true;
                }
                plugin.games().leave(p);
                if (!plugin.network().handleLeave(p)) plugin.network().toFallback(p);
            }
            case "list" -> {
                Msg.send(s, "<txt>Partien:");
                for (Game g : plugin.games().all()) {
                    String st = switch (g.state()) {
                        case WAITING -> "<ok>wartet";
                        case COUNTDOWN -> "<acc>startet";
                        case RUNNING -> "<blood>Runde " + g.round();
                        case ENDING -> "<mut>endet";
                    };
                    s.sendMessage(Msg.mm(" <dim>#" + g.id + " <txt>" + Msg.esc(g.map.display) + " <mut>(" + g.theme.name + ") "
                            + st + " <dim>· <txt>" + g.playerCount() + "/" + g.maxPlayers()));
                }
            }
            case "start" -> {
                if (!s.hasPermission("zombies.start")) {
                    Msg.send(s, "<bad>Dazu hast du keine Rechte.");
                    return true;
                }
                Game g = p != null ? plugin.games().get(p) : (a.length > 1 ? plugin.games().byMap(a[1]) : null);
                if (g == null) Msg.send(s, "<bad>Keine Partie gefunden.");
                else {
                    g.forceStart();
                    Msg.send(s, "<ok>Partie startet gleich.");
                }
            }
            case "stop" -> {
                if (!s.hasPermission("zombies.admin")) {
                    Msg.send(s, "<bad>Dazu hast du keine Rechte.");
                    return true;
                }
                Game g = a.length > 1 ? plugin.games().byMap(a[1]) : p != null ? plugin.games().get(p) : null;
                if (g == null) Msg.send(s, "<bad>Keine Partie gefunden.");
                else {
                    g.end(false);
                    Msg.send(s, "<ok>Partie beendet.");
                }
            }
            case "gold" -> {
                // /zombies gold [spieler] [menge]  (Reihenfolge egal)
                if (!s.hasPermission("zombies.admin")) return true;
                Player target = p;
                int amount = 10000;
                for (int i = 1; i < a.length; i++) {
                    try {
                        amount = Integer.parseInt(a[i]);
                    } catch (NumberFormatException e) {
                        Player t = Bukkit.getPlayerExact(a[i]);
                        if (t == null) {
                            Msg.send(s, "<bad>Spieler " + Msg.esc(a[i]) + " nicht gefunden.");
                            return true;
                        }
                        target = t;
                    }
                }
                if (target == null) return true;
                Game g = plugin.games().get(target);
                if (g == null || g.zp(target) == null) {
                    Msg.send(s, "<bad>" + Msg.esc(target.getName()) + " ist in keiner Partie.");
                    return true;
                }
                g.zp(target).addGold(amount);
                Msg.send(s, "<g>+" + Msg.num(amount) + " Gold <mut>für " + Msg.esc(target.getName()) + " <dim>(Test)");
            }
            case "rang", "rank" -> {
                Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : p;
                if (t == null) {
                    Msg.send(s, "<bad>Spieler nicht online.");
                    return true;
                }
                var r = plugin.ranks().rank(t);
                Msg.send(s, "<mut>Rang von <txt>" + Msg.esc(t.getName()) + "<mut>: <txt>" + r.name() + " <dim>(" + plugin.ranks().why(t) + ")");
                s.sendMessage(Msg.mm(" <mut>Anzeige: ").append(plugin.ranks().display(t)));
            }
            case "stats" -> {
                UUID id;
                String name;
                if (a.length > 1) {
                    Player t = Bukkit.getPlayerExact(a[1]);
                    id = t != null ? t.getUniqueId() : plugin.stats().byName(a[1]);
                    name = a[1];
                } else if (p != null) {
                    id = p.getUniqueId();
                    name = p.getName();
                } else return true;
                if (id == null) {
                    Msg.send(s, "<bad>Keine Statistiken gefunden.");
                    return true;
                }
                Stats.Entry e = plugin.stats().get(id);
                Msg.send(s, "<txt><b>Statistiken von " + Msg.esc(name) + "</b>");
                {
                    long have = de.crafterteam.zombies.stats.Stats.progress(e.xp);
                    long need = de.crafterteam.zombies.stats.Stats.need(e.level());
                    s.sendMessage(Msg.mm(" <info>✦ Level " + e.level() + " " + Msg.bar(have, need, 14, "info", "dim") + " <dim>" + have + "/" + need + " XP"));
                }
                s.sendMessage(Msg.mm(" <mut>Partien: <txt>" + e.games + " <dim>· <mut>Siege: <ok>" + e.wins + " <dim>· <mut>Beste Runde: <blood>" + e.bestRound));
                s.sendMessage(Msg.mm(" <mut>Kills: <txt>" + Msg.num(e.kills) + " <dim>· <mut>Kopfschüsse: <txt>" + Msg.num(e.headshots)));
                s.sendMessage(Msg.mm(" <mut>Am Boden: <txt>" + e.downs + " <dim>· <mut>Belebt: <txt>" + e.revives + " <dim>· <mut>Gestorben: <txt>" + e.deaths));
                s.sendMessage(Msg.mm(" <mut>Gold verdient: <g>" + Msg.num(e.gold) + " <dim>· <mut>Runden gesamt: <txt>" + e.rounds));
                s.sendMessage(Msg.mm(" <mut>Schaden: <txt>" + Msg.num(e.damage) + " <dim>· <mut>Meiste Kills: <txt>" + e.bestKills + " <dim>· <acc>★ MVP: <txt>" + e.mvps));
                if (e.soloGames > 0)
                    s.sendMessage(Msg.mm(" <info>Solo-Übung: <mut>Partien <txt>" + e.soloGames + " <dim>· <mut>Beste Runde <blood>" + e.soloBestRound
                            + " <dim>· <mut>Kills <txt>" + Msg.num(e.soloKills) + " <dim>· <mut>✦ <txt>" + Msg.num(e.soloHeadshots)));
                long ot = plugin.proxy().onlineTime(id);
                if (ot > 0) s.sendMessage(Msg.mm(" <mut>Onlinezeit (Netzwerk): <txt>" + ot / 3_600_000 + "h " + (ot / 60_000) % 60 + "m"));
            }
            default -> {
                Msg.send(s, "<txt><b>Zombies</b>");
                s.sendMessage(Msg.mm(" <pri>/zombies join [map] <dim>– <mut>Partie beitreten"));
                s.sendMessage(Msg.mm(" <pri>/zombies leave <dim>– <mut>Partie verlassen"));
                s.sendMessage(Msg.mm(" <pri>/zombies list <dim>– <mut>alle Partien"));
                s.sendMessage(Msg.mm(" <pri>/maps <dim>– <mut>Map wählen / zuschauen · <pri>/spectate [map]"));
                s.sendMessage(Msg.mm(" <pri>/solo <dim>– <mut>Solo-Übung (eigene Statistik)"));
                s.sendMessage(Msg.mm(" <pri>/folgen <spieler> <dim>– <mut>als Toter/Zuschauer zu Mitspielern"));
                s.sendMessage(Msg.mm(" <pri>/rekorde <dim>– <mut>schnellste Teams pro Map (Runde 10/20/30)"));
                s.sendMessage(Msg.mm(" <pri>/erfolge /aufgaben /woche /saison /prestige <dim>– <mut>Fortschritt & Herausforderungen"));
                s.sendMessage(Msg.mm(" <dim>Im Spiel: Q = Granate · Shift+F = Schnellchat · F = Markieren"));
                if (s.hasPermission("zombies.admin")) s.sendMessage(Msg.mm(" <pri>/zb admin <dim>– <mut>Admin-Werkzeuge"));
                s.sendMessage(Msg.mm(" <pri>/kosmetik <dim>– <mut>Kill-Effekte & Schuss-Spuren"));
                s.sendMessage(Msg.mm(" <dim>Kurzbefehle: /stats /leave /maps /solo /kosmetik /rang – ohne /zb"));
                s.sendMessage(Msg.mm(" <pri>/zombies stats [spieler] <dim>– <mut>Statistiken"));
                s.sendMessage(Msg.mm(" <pri>/zombies rang [spieler] <dim>– <mut>erkannten Rang anzeigen"));
                if (s.hasPermission("zombies.start")) s.sendMessage(Msg.mm(" <pri>/zombies start <dim>– <mut>Countdown verkürzen"));
                if (s.hasPermission("zombies.admin")) s.sendMessage(Msg.mm(" <pri>/zombies stop [map] · gold [n] <dim>– <mut>Admin · <pri>/zsetup <dim>– Maps"));
            }
        }
        return true;
    }

    /** Direktbefehle (/stats, /maps, /leave, /solo …) = /zombies <befehl> … */
    private static String[] direct(Command cmd, String[] a) {
        String n = cmd.getName().toLowerCase();
        if (n.equals("zombies")) return a;
        String[] r = new String[a.length + 1];
        r[0] = n;
        System.arraycopy(a, 0, r, 1, a.length);
        return r;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command c, @NotNull String l, String @NotNull [] a) {
        if (!c.getName().equalsIgnoreCase("zombies")) {
            String[] r = direct(c, a);
            if (r.length == 2 && List.of("stats", "rang", "folgen").contains(r[0])) return null;
            if (r.length == 2 && r[0].equals("join")) return plugin.games().all().stream().map(g -> g.map.id).filter(x -> x.startsWith(r[1].toLowerCase())).toList();
            return List.of();
        }
        if (a.length == 1) {
            List<String> subs = new ArrayList<>(List.of("join", "leave", "list", "stats", "rang", "maps", "spectate", "solo", "kosmetik", "tp", "rekorde", "erfolge", "aufgaben", "prestige", "woche", "saison"));
            if (s.hasPermission("zombies.start")) subs.add("start");
            if (s.hasPermission("zombies.admin")) subs.addAll(List.of("stop", "gold"));
            return subs.stream().filter(x -> x.startsWith(a[0].toLowerCase())).toList();
        }
        if (a.length == 2 && (a[0].equalsIgnoreCase("gold") || a[0].equalsIgnoreCase("rang") || a[0].equalsIgnoreCase("tp"))) return null;
        if (a.length == 2 && List.of("join", "stop", "start", "spectate").contains(a[0].toLowerCase()))
            return plugin.games().all().stream().map(g -> g.map.id).filter(x -> x.startsWith(a[1].toLowerCase())).toList();
        return null;
    }
}
