package de.crafterteam.zombies.game;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.content.MobType;
import de.crafterteam.zombies.content.Perk;
import de.crafterteam.zombies.content.Theme;
import de.crafterteam.zombies.content.Weapon;
import de.crafterteam.zombies.map.ZMap;
import de.crafterteam.zombies.util.Items;
import de.crafterteam.zombies.util.Loc;
import de.crafterteam.zombies.util.Msg;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Eine Zombies-Partie auf einer Map (max. 4 Spieler). */
public final class Game {

    public enum State { WAITING, COUNTDOWN, RUNNING, ENDING }

    public enum Difficulty {
        NORMAL("Normal", "<ok>", 1.0, 1.0), SCHWER("Schwer", "<acc>", 1.5, 1.3), HOELLE("Hölle", "<blood>", 2.2, 1.7);
        public final String display, color;
        public final double health, damage;

        Difficulty(String display, String color, double health, double damage) {
            this.display = display;
            this.color = color;
            this.health = health;
            this.damage = damage;
        }
    }

    public enum PowerUp {
        INSTAKILL("Sofort-Tod", "pu_instakill", "<blood>"), MAXAMMO("Volle Munition", "pu_maxammo", "<info>"),
        DOUBLEGOLD("Doppeltes Gold", "pu_doublegold", "<g>"), CARPENTER("Zimmermann", "pu_carpenter", "<acc>"),
        BONUSGOLD("Goldregen", "pu_bonusgold", "<g>"), TOTEM("Schutzengel", "", "<ok>");
        public final String display, icon, color;

        PowerUp(String display, String icon, String color) {
            this.display = display;
            this.icon = icon;
            this.color = color;
        }
    }

    private record Drop(PowerUp type, ItemDisplay item, TextDisplay label, long expires) {
    }

    private static final class LuckyRoll {
        UUID owner;
        Weapon result;
        long rollEnd, takeEnd;
        ItemDisplay display;
    }

    private final ZombiesPlugin plugin;
    public final int id;
    public final ZMap map;
    public Theme theme;
    private final Theme mapTheme;
    private State state = State.WAITING;
    private Difficulty difficulty = Difficulty.NORMAL;
    private final Map<UUID, ZPlayer> players = new LinkedHashMap<>();
    /** Verbindung verloren – dürfen innerhalb von game.rejoin-seconds zurück. */
    private final Map<UUID, ZPlayer> disconnected = new LinkedHashMap<>();
    private final Map<UUID, Long> disconnectedAt = new HashMap<>();
    private final Map<UUID, Long> pingCooldown = new HashMap<>();
    /** Zuschauer (volle oder laufende Partie) – zählen nicht als Spieler. */
    private final Set<UUID> spectators = new HashSet<>();
    private final List<Entity> leaderboard = new ArrayList<>();
    private final Set<String> openRooms = new HashSet<>();
    private final Set<String> openDoors = new HashSet<>();
    private final Map<String, Integer> windowStage = new HashMap<>();
    private final Map<UUID, Integer> repairProgress = new HashMap<>();
    private final List<Entity> holograms = new ArrayList<>();
    private final Map<String, java.util.List<Entity>> doorHolos = new HashMap<>();
    private final List<Drop> drops = new ArrayList<>();
    private final Map<String, LuckyRoll> lucky = new HashMap<>();
    /** Wandernde Glückskiste: nur eine Kiste ist aktiv, nach einigen Öffnungen zieht sie um. */
    private final Map<String, TextDisplay> luckyHolo = new HashMap<>();
    private String luckyActive;
    private int luckyUses, luckyMoveAt;
    public final Horde horde;
    private GameMap orientation;
    private final Atmosphere atmosphere;
    private boolean power;
    private int round, countdown, dragonPrice, dropsThisRound;
    private long nextRoundAt, startedAt, instaKillUntil, doubleGoldUntil;
    private boolean bonusGoldUsed, won, forced;
    /** Solo-Übung: 1 Spieler, eigene Statistik, keine Coins. */
    private boolean solo;
    private Special special = Special.NONE;
    private int lastSpecialRound = -99;

    /** Sonderrunden (zufällig, nicht in Boss-Runden). */
    public enum Special {
        NONE("", ""),
        GOLDRAUSCH("<g><b>💰 GOLDRAUSCH", "<mut>Doppeltes Gold in dieser Runde!"),
        NEBEL("<dim><b>🌫 NEBELRUNDE", "<mut>Kaum Sicht – bleibt zusammen!"),
        KOETER("<blood><b>🐺 KÖTER-RUNDE", "<mut>Nur schnelle Köter – zielt gut!"),
        RIESEN("<acc><b>⛰ RIESENRUNDE", "<mut>Weniger Gegner, aber riesig und zäh"),
        HETZJAGD("<bad><b>⚡ HETZJAGD", "<mut>Alle Gegner sind schneller!");
        public final String title, sub;

        Special(String t, String s) {
            title = t;
            sub = s;
        }
    }

    public Special special() {
        return special;
    }

    public boolean solo() {
        return solo;
    }

    /**
     * Leichter Einstieg: Faktor für die ersten Runden (easy-start.<key> in Runde 1, steigt linear bis easy-start.rounds auf 1).
     */
    public double easy(String key) {
        var c = plugin.getConfig();
        if (!c.getBoolean("easy-start.enabled", true)) return 1.0;
        int until = c.getInt("easy-start.rounds", 6);
        double base = c.getDouble("easy-start." + key, 1.0);
        if (round >= until || until <= 1) return 1.0;
        double t = (Math.max(1, round) - 1) / (double) (until - 1);
        return base + (1.0 - base) * t;
    }
    private BukkitTask task;
    private int tickCount;
    private final Scoreboard board;
    private final String[] lastLines = new String[15];
    private final Objective sidebar;
    private final BossBar bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.GREEN, BossBar.Overlay.NOTCHED_10);

    public Game(ZombiesPlugin plugin, int id, ZMap map, Theme theme) {
        this.plugin = plugin;
        this.id = id;
        this.map = map;
        this.theme = theme;
        this.mapTheme = theme;
        this.horde = new Horde(plugin, this);
        this.atmosphere = new Atmosphere(plugin, this);
        board = Bukkit.getScoreboardManager().getNewScoreboard();
        sidebar = board.registerNewObjective("zombies", Criteria.DUMMY, Msg.mm(Msg.LOGO));
        sidebar.setDisplaySlot(DisplaySlot.SIDEBAR);
        sidebar.numberFormat(NumberFormat.blank());
        prepareWorld();
        resetMap();
        try {
            orientation = new GameMap(plugin, this);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Karte für " + map.id + " nicht erstellt: " + e.getMessage());
        }
        // Partien versetzt takten, damit nicht alle im selben Tick rechnen
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 5L + id % 5, 5L);
    }

    /** Alle n Ticks (Vielfaches von 5) – zählt die eigenen Durchläufe, unabhängig vom Server-Tick beim Start. */
    private boolean every(int ticks) {
        return tickCount % (ticks / 5) == 0;
    }

    public Scoreboard board() {
        return board;
    }

    // ── Getter ───────────────────────────────────────────────────────

    public State state() {
        return state;
    }

    public int round() {
        return round;
    }

    public Difficulty difficulty() {
        return difficulty;
    }

    public boolean power() {
        return power;
    }

    public int maxRounds() {
        return map.maxRounds > 0 ? map.maxRounds : theme.rounds;
    }

    public boolean endless() {
        return plugin.getConfig().getBoolean("game.endless", false) || survivedAll;
    }

    // ── Wöchentliche Herausforderung ─────────────────────────────────

    public enum Weekly {
        HORDE("Doppelte Horde", "Doppelt so viele Gegner – dafür 25 % mehr Gold"),
        GLASKANONE("Glaskanone", "Deine Waffen machen doppelten Schaden – du nimmst aber auch doppelten"),
        HETZE("Hetzjagd", "Alle Gegner sind 35 % schneller"),
        PISTOLEN("Nur Pistole", "Keine Waffen-Shops & Glückskiste – nur Pistole, Messer & Maschinen"),
        FINSTERNIS("Finsternis", "Die ganze Partie über herrscht Dunkelheit"),
        SPARFUCHS("Sparfuchs", "Nur 60 % Gold – teilt es euch gut ein");
        public final String display, desc;

        Weekly(String d, String desc) {
            display = d;
            this.desc = desc;
        }

        /** Herausforderung dieser Woche. */
        public static Weekly current() {
            int week = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Berlin")).get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR);
            return values()[week % values().length];
        }

        public static String weekKey() {
            var d = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Berlin"));
            return d.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR) + "-W" + d.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR);
        }
    }

    private boolean weekly;

    public boolean weekly() {
        return weekly;
    }

    public boolean weekly(Weekly w) {
        return weekly && Weekly.current() == w;
    }

    public void setWeekly(boolean on) {
        if (!plugin.getConfig().getBoolean("weekly.enabled", true)) return;
        weekly = on;
        Weekly w = Weekly.current();
        broadcast(on ? "<acc>🏆 Wochen-Challenge aktiv: <txt><b>" + w.display + "</b> <dim>– " + w.desc + " <acc>(+50 % Coins)"
                : "<mut>Wochen-Challenge ausgeschaltet.");
    }

    public void setTheme(Theme t) {
        if (t == null || state == State.RUNNING || state == State.ENDING) return;
        theme = t;
        broadcast("<mut>Thema: <txt>" + Msg.esc(t.name));
    }

    /** Boss-Auftritt: Titel, Blitz, kurze Pause des Bosses. */
    void bossIntro(Horde.ZMob m) {
        World w = world();
        LivingEntity e = m.entity;
        w.strikeLightningEffect(e.getLocation());
        if (e instanceof org.bukkit.entity.Mob mob) {
            mob.setAI(false);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (e.isValid()) mob.setAI(true);
            }, 50L);
        }
        e.setGlowing(true);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (e.isValid() && !horde.isGlowingLast(e)) e.setGlowing(false);
        }, 100L);
        for (ZPlayer z : players.values()) {
            Player p = z.player();
            if (p == null) continue;
            p.showTitle(Title.title(Msg.mm("<blood><b>⚠ " + Msg.esc(m.type.name) + " ⚠"), Msg.mm("<mut>Ein Boss ist erschienen!"),
                    Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2500), Duration.ofMillis(600))));
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 50, 0, false, false));
        }
        announce("boss");
        w.spawnParticle(Particle.SOUL_FIRE_FLAME, e.getLocation().add(0, 1, 0), 80, 1.2, 1, 1.2, 0.05);
    }

    // ── Ansager ──────────────────────────────────────────────────────

    private static final Map<String, String[]> ANNOUNCER = Map.of(
            "round", new String[]{"Sie kommen wieder …", "Haltet die Fenster!", "Die nächste Welle rollt an.", "Nachladen – jetzt!", "Lasst niemanden zurück!"},
            "boss", new String[]{"Etwas Großes nähert sich …", "Das ist kein normaler Gegner!", "Konzentriert euer Feuer!"},
            "power", new String[]{"Strom ist an – jetzt wird aufgerüstet!", "Die Maschinen erwachen."},
            "lucky", new String[]{"Die Glückskiste ist weitergezogen.", "Wo steckt die Kiste jetzt?"},
            "last", new String[]{"Nur noch wenige!", "Fast geschafft – macht sie fertig!"},
            "special", new String[]{"Heute läuft etwas anders …", "Seid auf alles gefasst!"},
            "win", new String[]{"Unglaublich – ihr habt überlebt!"},
            "lose", new String[]{"Die Horde hat gewonnen …", "Das war's. Diesmal."});

    /** Ansager-Spruch + Sound (eigene Sounds aus dem Ressourcenpaket: zombies:announcer.&lt;ereignis&gt;). */
    public void announce(String event) {
        if (!plugin.getConfig().getBoolean("announcer.enabled", true)) return;
        String[] lines = ANNOUNCER.get(event);
        if (lines == null) return;
        String line = lines[ThreadLocalRandom.current().nextInt(lines.length)];
        String sound = plugin.getConfig().getString("announcer.sounds." + event, "zombies:announcer." + event);
        for (ZPlayer z : players.values()) {
            Player p = z.player();
            if (p == null) continue;
            if (plugin.getConfig().getBoolean("announcer.chat", true)) Msg.send(p, "<dark_red>📢 <i><gray>" + line);
            if (sound != null && !sound.isBlank()) p.playSound(p.getLocation(), sound, org.bukkit.SoundCategory.VOICE, 1f, 1f);
        }
    }

    /** Alle Runden geschafft → Endlos-Modus läuft (zählt als Sieg). */
    private boolean survivedAll;
    private boolean lastAnnounced;

    /** Von der Horde: nur noch wenige Gegner übrig. */
    void lastMobs() {
        if (lastAnnounced) return;
        lastAnnounced = true;
        announce("last");
    }

    public Collection<ZPlayer> players() {
        return players.values();
    }

    public int playerCount() {
        return players.size();
    }

    public int maxPlayers() {
        return map.maxPlayers;
    }

    /** Mindestens game.min-players (Standard 2) – auch wenn die Map weniger erlaubt. */
    public int minPlayers() {
        return Math.min(map.maxPlayers, Math.max(map.minPlayers, plugin.getConfig().getInt("game.min-players", 2)));
    }

    public ZPlayer zp(Player p) {
        return players.get(p.getUniqueId());
    }

    public World world() {
        return map.bukkitWorld();
    }

    public boolean joinable() {
        return !solo && (state == State.WAITING || state == State.COUNTDOWN) && players.size() < map.maxPlayers;
    }

    public List<ZPlayer> alivePlayers() {
        List<ZPlayer> l = new ArrayList<>();
        for (ZPlayer z : players.values()) if (z.alive() && z.player() != null) l.add(z);
        return l;
    }

    public boolean roomOpen(String room) {
        return openRooms.contains(room);
    }

    public int windowStage(ZMap.Window w) {
        return windowStage.getOrDefault(w.id, w.blocks.size());
    }

    public boolean instaKill() {
        return Bukkit.getCurrentTick() < instaKillUntil;
    }

    public double goldMultiplier() {
        double m = Bukkit.getCurrentTick() < doubleGoldUntil ? 2.0 : 1.0;
        if (weekly(Weekly.HORDE)) m *= 1.25;
        if (weekly(Weekly.SPARFUCHS)) m *= 0.6;
        return special == Special.GOLDRAUSCH ? m * 2 : m;
    }

    /** Solo-Übung starten (nur wenn man allein in der Wartelobby ist). */
    public boolean startSolo(Player p) {
        if (!plugin.getConfig().getBoolean("solo.enabled", true)) {
            Msg.send(p, "<bad>Der Übungsmodus ist deaktiviert.");
            return false;
        }
        if ((state != State.WAITING && state != State.COUNTDOWN) || players.size() != 1 || zp(p) == null) {
            Msg.send(p, "<bad>Solo-Übung geht nur, wenn du allein in der Wartelobby bist.");
            return false;
        }
        solo = true;
        forced = true;
        state = State.COUNTDOWN;
        countdown = 5;
        Msg.send(p, "<info>🎯 Solo-Übung startet! <mut>Keine Coins, eigene Solo-Statistik (/stats).");
        return true;
    }

    public void setDifficulty(Difficulty d) {
        difficulty = d;
        broadcast("Schwierigkeit: " + d.color + d.display);
    }

    // ── Welt & Map ───────────────────────────────────────────────────

    private void prepareWorld() {
        World w = world();
        if (w == null) return;
        rule(w, false, "doMobSpawning", "spawn_mobs", "doDaylightCycle", "advance_time", "doWeatherCycle", "advance_weather",
                "doFireTick", "fire_spread_radius_around_player", "mobGriefing", "mob_griefing", "announceAdvancements", "show_advancement_messages",
                "doInsomnia", "spawn_phantoms", "doPatrolSpawning", "spawn_patrols", "doTraderSpawning", "spawn_wandering_traders",
                "doMobLoot", "mob_drops");
        rule(w, true, "keepInventory", "keep_inventory");
        w.setTime(plugin.getConfig().getLong("game.world-time", 18000L));
        // Wichtig: auf "Friedlich" verschwinden Monster sofort und machen keinen Schaden
        try {
            w.setDifficulty(org.bukkit.Difficulty.valueOf(plugin.getConfig().getString("game.world-difficulty", "HARD").toUpperCase()));
        } catch (IllegalArgumentException e) {
            w.setDifficulty(org.bukkit.Difficulty.HARD);
        }
        if (w.getDifficulty() == org.bukkit.Difficulty.PEACEFUL)
            plugin.getLogger().warning("Welt " + w.getName() + " steht auf FRIEDLICH – Gegner verschwinden! Setze game.world-difficulty auf HARD.");
        w.setStorm(false);
    }

    @SuppressWarnings({"unchecked", "rawtypes", "deprecation"})
    private static void rule(World w, boolean value, String... names) {
        for (org.bukkit.GameRule r : org.bukkit.GameRule.values()) {
            if (r.getType() != Boolean.class) continue;
            for (String n : names) if (r.getName().equalsIgnoreCase(n)) w.setGameRule(r, value);
        }
    }

    /** Türen & Barrikaden wiederherstellen, Anzeigen neu aufbauen. */
    public void resetMap() {
        World w = world();
        horde.clear();
        clearDrops();
        clearSupply();
        traps.clear();
        trapOwner.clear();
        fires.clear();
        clearSecrets();
        themeVotes.clear();
        repairProgress.clear();
        pingCooldown.clear();
        elevatorBusy.clear();
        for (LuckyRoll r : lucky.values()) if (r.display != null) r.display.remove();
        lucky.clear();
        if (atmosphere != null) atmosphere.reset();
        openRooms.clear();
        openRooms.add(map.startRoom);
        openDoors.clear();
        windowStage.clear();
        power = false;
        round = 0;
        dragonPrice = plugin.getConfig().getInt("prices.dragon", 3000);
        instaKillUntil = doubleGoldUntil = 0;
        bonusGoldUsed = false;
        won = false;
        if (w == null) return;
        for (ZMap.Door d : map.doors.values()) for (ZMap.SavedBlock b : d.blocks) b.restore(w);
        for (ZMap.Window win : map.windows.values()) for (ZMap.SavedBlock b : win.blocks) b.restore(w);
        for (ZMap.Shop s : map.shops.values()) {
            if (s.type == ZMap.ShopType.POWER) {
                Block b = w.getBlockAt(s.x, s.y, s.z);
                if (b.getBlockData() instanceof org.bukkit.block.data.Powerable pw) {
                    pw.setPowered(false);
                    b.setBlockData(pw, false);
                }
            }
        }
        spawnHolograms();
        luckyActive = null;
        moveLucky(false);
        showLeaderboard();
    }

    private void spawnHolograms() {
        for (Entity e : holograms) e.remove();
        holograms.clear();
        doorHolos.clear();
        World w = world();
        if (w == null) return;
        luckyHolo.clear();
        for (ZMap.Shop s : map.shops.values()) {
            String[] text = shopText(s);
            if (s.type == ZMap.ShopType.LUCKY) {
                TextDisplay t = text(luckyCenter(s).add(0, 1.35, 0), text[0] + "\n" + text[1]);
                holograms.add(t);
                luckyHolo.put(s.id, t);
                continue;
            }
            if (s.frame) {
                // Itemrahmen des Erbauers: Ware in den Rahmen, Schild knapp darüber
                ItemStack icon = shopIcon(s);
                boolean found = false;
                for (Entity e : w.getNearbyEntities(s.loc(w).add(0, 0.5, 0), 0.7, 0.7, 0.7)) {
                    if (e instanceof org.bukkit.entity.ItemFrame f) {
                        if (icon != null) f.setItem(icon, false);
                        f.setFixed(true);
                        f.setInvulnerable(true);
                        found = true;
                    }
                }
                if (!found) {
                    // Schild-Shop (z. B. Sackgasse): eigenen Rahmen an die Wand hängen
                    org.bukkit.block.BlockFace face = s.fx > 0 ? org.bukkit.block.BlockFace.EAST : s.fx < 0 ? org.bukkit.block.BlockFace.WEST
                            : s.fz > 0 ? org.bukkit.block.BlockFace.SOUTH : org.bukkit.block.BlockFace.NORTH;
                    try {
                        org.bukkit.entity.ItemFrame f = w.spawn(new Location(w, s.x, s.y, s.z), org.bukkit.entity.GlowItemFrame.class, fr -> {
                            fr.setFacingDirection(face, true);
                            fr.setPersistent(false);
                            if (icon != null) fr.setItem(icon, false);
                            fr.setFixed(true);
                            fr.setInvulnerable(true);
                            tagEntity(fr);
                        });
                        holograms.add(f);
                    } catch (IllegalArgumentException ex) {
                        plugin.getLogger().fine("Rahmen für Shop " + s.id + " passt nicht: " + ex.getMessage());
                    }
                }
                holograms.add(text(s.loc(w).add(s.fx * 0.15, 1.05, s.fz * 0.15), text[0] + "\n" + text[1]));
                continue;
            }
            Location l = s.loc(w).add(0, 1.15, 0);
            // Text von Wänden wegrücken, damit er nicht in der Wand steckt
            Location tl = l.clone().add(0, 0.55, 0);
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                Block nb = w.getBlockAt(s.x + d[0], s.y + 1, s.z + d[1]);
                if (nb.getType().isOccluding()) tl.add(-d[0] * 0.45, 0, -d[1] * 0.45);
            }
            holograms.add(text(tl, text[0] + "\n" + text[1]));
            ItemStack icon = shopIcon(s);
            if (icon != null) {
                ItemDisplay d = w.spawn(l.clone().add(0, 0.2, 0), ItemDisplay.class, e -> {
                    e.setItemStack(icon);
                    e.setBillboard(Display.Billboard.VERTICAL);
                    e.setPersistent(false);
                    e.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.45f), new AxisAngle4f()));
                    tagEntity(e);
                });
                holograms.add(d);
            }
        }
        for (ZMap.Door d : map.doors.values()) {
            ZMap.Room ra = map.rooms.get(d.roomA), rb = map.rooms.get(d.roomB);
            String name = (ra != null ? ra.name : d.roomA) + " <dim>⇄</dim> " + (rb != null ? rb.name : d.roomB);
            String label = "<txt><b>" + name + "</b>\n<mut>Rechtsklick: <g>" + Msg.num(d.price) + " Gold";
            // vor die Tür (beidseitig), nicht in die Wand
            boolean thinX = d.min.getBlockX() == d.max.getBlockX();
            boolean thinZ = d.min.getBlockZ() == d.max.getBlockZ();
            Location c = d.center(w);
            c.setY(d.min.getBlockY() + 1.6);
            java.util.List<Entity> list = new ArrayList<>();
            for (int side : new int[]{-1, 1}) {
                Location at = c.clone().add(thinX ? side * 1.1 : 0, 0, thinZ && !thinX ? side * 1.1 : 0);
                if (!at.getBlock().isPassable()) continue;
                TextDisplay t = text(at, label);
                holograms.add(t);
                list.add(t);
            }
            doorHolos.put(d.id, list);
        }
        for (ZMap.Elevator e : map.elevators.values()) {
            for (ZMap.Stop st : e.stops) {
                Location stand = Loc.parse(w, st.stand);
                if (stand == null) continue;
                StringBuilder to = new StringBuilder();
                for (ZMap.Stop o : e.stops) if (o != st) to.append(to.length() == 0 ? "" : ", ").append(o.name);
                Location at = new Location(w, st.door.getX() + 0.5, st.door.getY() + 2.3, st.door.getZ() + 0.5)
                        .add(stand.toVector().subtract(new org.bukkit.util.Vector(st.door.getX() + 0.5, stand.getY(), st.door.getZ() + 0.5)).setY(0).multiply(0.6));
                holograms.add(text(at, "<info><b>⇅ " + Msg.esc(e.name) + "</b>\n<mut>nach <txt>" + Msg.esc(to.toString()) + "\n<dim>Tür anklicken"));
            }
        }
    }

    private TextDisplay text(Location l, String mini) {
        return l.getWorld().spawn(l, TextDisplay.class, e -> {
            e.text(Msg.mm(mini));
            e.setBillboard(Display.Billboard.CENTER);
            e.setPersistent(false);
            e.setShadowed(true);
            e.setBackgroundColor(Color.fromARGB(90, 0, 0, 0));
            e.setViewRange(0.35f);
            e.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.8f), new AxisAngle4f()));
            tagEntity(e);
        });
    }

    public void tagEntity(Entity e) {
        e.getPersistentDataContainer().set(plugin.gameKey(), PersistentDataType.INTEGER, id);
    }

    private String[] shopText(ZMap.Shop s) {
        String price = "<g>" + Msg.num(s.price) + " Gold";
        return switch (s.type) {
            case WEAPON -> {
                Weapon w = Weapon.get(s.arg);
                yield new String[]{"<pri><b>" + (w == null ? s.arg : w.name()) + "</b>", price + " <dim>· Munition: <g>" + Msg.num(s.price / 2)};
            }
            case ARMOR -> new String[]{"<info><b>" + armorName(s.arg) + "</b>", price};
            case PERK -> {
                Perk p = Perk.of(s.arg);
                yield new String[]{"<" + (p == null ? "acc" : "color:" + p.color) + "><b>" + (p == null ? s.arg : p.display) + "</b>",
                        price + (plugin.getConfig().getBoolean("game.perks-need-power", true) ? " <dim>· braucht Strom" : "")};
            }
            case POWER -> new String[]{"<acc><b>⚡ Stromschalter</b>", "<mut>Rechtsklick zum Einschalten"};
            case ULTIMATE -> new String[]{"<ok><b>Ultimate-Maschine</b>", price + " <dim>· verbessert deine Waffe"};
            case TEAM -> new String[]{"<info><b>Team-Maschine</b>", "<mut>Rechtsklick für Hilfe im Team"};
            case LUCKY -> new String[]{"<light_purple><b>Glückskiste</b>", price + " <dim>· zufällige Waffe"};
            case UPGRADE -> new String[]{"<gradient:#7CFF9B:#4FD1FF><b>Veredler</b></gradient>", price + " <dim>· Element für deine Waffe · braucht Strom"};
            case TRAP -> new String[]{"<#FF5A28><b>" + ("feuer".equals(s.arg) ? "🔥 Feuerfalle" : "⚡ Elektrofalle") + "</b>", price + " <dim>· " + plugin.getConfig().getInt("traps.seconds", 20) + " s aktiv"};
        };
    }

    private ItemStack shopIcon(ZMap.Shop s) {
        return switch (s.type) {
            case WEAPON -> {
                Weapon w = Weapon.get(s.arg);
                yield w == null ? null : Items.model(new ItemStack(w.material()), w.model(0));
            }
            case ARMOR -> {
                Material m = s.frame ? armorPiece(s.arg) : armorMaterial(s.arg);
                yield new ItemStack(m);
            }
            case PERK -> {
                Perk p = Perk.of(s.arg);
                yield p == null ? null : Items.model(new ItemStack(Material.POTION), p.icon());
            }
            case POWER -> Items.model(new ItemStack(Material.LIGHTNING_ROD), "power");
            case ULTIMATE -> Items.model(new ItemStack(Material.ANVIL), "ultimate");
            case TEAM -> Items.model(new ItemStack(Material.BEACON), "teammachine");
            case LUCKY -> null;
            case UPGRADE -> new ItemStack(Material.SMITHING_TABLE);
            case TRAP -> new ItemStack("feuer".equals(s.arg) ? Material.BLAZE_POWDER : Material.LIGHTNING_ROD);
        };
    }

    // ── Beitreten / Verlassen ───────────────────────────────────────

    public boolean join(Player p) {
        if (!joinable() || players.containsKey(p.getUniqueId())) return false;
        Location spawn = map.spawn();
        if (spawn == null) return false;
        ZPlayer z = new ZPlayer(p);
        players.put(p.getUniqueId(), z);
        resetPlayer(p);
        p.teleport(spawn);
        p.setScoreboard(board);
        p.showBossBar(bar);
        giveLobbyItems(p);
        broadcast("<dark_gray>[<ok>+</ok>]</dark_gray> " + plugin.ranks().coloredName(p) + " <mut>ist beigetreten <dim>(" + players.size() + "/" + map.maxPlayers + ")");
        if (state == State.WAITING && players.size() >= minPlayers()) startCountdown();
        if (state == State.COUNTDOWN && players.size() >= map.maxPlayers && countdown > 10) countdown = 10;
        return true;
    }

    public void leave(Player p, boolean silent) {
        ZPlayer z = players.remove(p.getUniqueId());
        if (z == null) return;
        themeVotes.remove(p.getUniqueId());
        if (z.downedLabel != null) z.downedLabel.remove();
        removeCorpse(z);
        p.hideBossBar(bar);
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        resetPlayer(p);
        if (!silent) broadcast("<dark_gray>[<bad>-</bad>]</dark_gray> " + plugin.ranks().coloredName(p) + " <mut>hat das Spiel verlassen.");
        if (state == State.RUNNING) {
            plugin.stats().record(z, round, false, false, solo, false);
            if (alivePlayers().isEmpty()) end(false);
        } else if (state == State.COUNTDOWN && players.size() < minPlayers() && !forced) {
            state = State.WAITING;
            broadcast("<bad>Zu wenige Spieler – Countdown abgebrochen.");
        }
        if (players.isEmpty() && state != State.WAITING) end(false);
    }

    /** Verbindungsabbruch während der Runde: Fortschritt (Gold, Waffen, Perks) bleibt erhalten. */
    public void disconnect(Player p) {
        ZPlayer z = players.remove(p.getUniqueId());
        if (z == null) return;
        if (z.downedLabel != null) z.downedLabel.remove();
        z.downedLabel = null;
        removeCorpse(z);
        pose(p, false);
        if (z.state == ZPlayer.State.DOWNED) z.state = ZPlayer.State.DEAD;
        disconnected.put(z.id, z);
        disconnectedAt.put(z.id, System.currentTimeMillis());
        p.hideBossBar(bar);
        int secs = plugin.getConfig().getInt("game.rejoin-seconds", 180);
        broadcast("<acc>" + Msg.esc(z.name) + " <mut>hat die Verbindung verloren – kann innerhalb von " + secs / 60 + " Min. zurückkommen.");
        if (players.isEmpty()) end(false);
        else if (alivePlayers().isEmpty()) end(false);
    }

    /** @return true, wenn der Spieler in diese laufende Partie zurückgeholt wurde */
    public boolean rejoin(Player p) {
        ZPlayer z = disconnected.get(p.getUniqueId());
        if (z == null || state != State.RUNNING) return false;
        disconnected.remove(z.id);
        disconnectedAt.remove(z.id);
        players.put(z.id, z);
        active(z);
        resetPlayer(p);
        Location to = map.spawn();
        for (ZPlayer o : alivePlayers()) if (o != z && o.player() != null) {
            to = o.player().getLocation();
            break;
        }
        if (z.state != ZPlayer.State.DEAD) z.state = ZPlayer.State.ALIVE;
        p.teleport(to);
        if (z.state == ZPlayer.State.DEAD) p.setGameMode(GameMode.SPECTATOR);
        else {
            if (z.perks.contains(Perk.ZAEHEIT)) {
                AttributeInstance mh = p.getAttribute(Attribute.MAX_HEALTH);
                if (mh != null) mh.setBaseValue(30);
            }
            renderInventory(z);
        }
        p.setScoreboard(board);
        p.showBossBar(bar);
        plugin.pack().send(p);
        broadcast("<ok>" + Msg.esc(z.name) + " ist zurück! <mut>(" + Msg.num(z.gold) + " Gold, Waffen & Perks erhalten)");
        return true;
    }

    private void expireDisconnected() {
        if (disconnected.isEmpty()) return;
        long limit = plugin.getConfig().getInt("game.rejoin-seconds", 180) * 1000L;
        var it = disconnected.values().iterator();
        while (it.hasNext()) {
            ZPlayer z = it.next();
            if (System.currentTimeMillis() - disconnectedAt.getOrDefault(z.id, 0L) > limit) {
                plugin.stats().record(z, round, false, false, solo, false);
                disconnectedAt.remove(z.id);
                it.remove();
            }
        }
    }

    /** F-Taste: Ort oder Gegner für das ganze Team markieren. */
    public void ping(ZPlayer z, Player p) {
        long now = Bukkit.getCurrentTick();
        if (pingCooldown.getOrDefault(z.id, 0L) > now || !z.alive()) return;
        pingCooldown.put(z.id, now + 30);
        Location eye = p.getEyeLocation();
        double dist = plugin.combat().blockDistance(eye, eye.getDirection(), 60);
        var hit = p.getWorld().rayTraceEntities(eye, eye.getDirection(), dist, 0.4, e -> horde.get(e) != null);
        String who = plugin.ranks().coloredName(p);
        if (hit != null && hit.getHitEntity() instanceof LivingEntity le) {
            le.setGlowing(true);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (le.isValid() && horde.get(le) != null && !horde.isGlowingLast(le)) le.setGlowing(false);
            }, 100L);
            MobType t = horde.type(le);
            for (ZPlayer o : players.values()) {
                Player op = o.player();
                if (op == null) continue;
                op.sendActionBar(Msg.mm("<blood>⚠ " + who + " <mut>markiert <txt>" + (t == null ? "Gegner" : t.name)));
                op.playSound(op.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 0.6f);
            }
            return;
        }
        Location at = eye.clone().add(eye.getDirection().multiply(Math.max(1, dist - 0.3)));
        TextDisplay marker = text(at.clone().add(0, 0.6, 0), "<acc><b>⬇</b>\n" + who);
        for (ZPlayer o : players.values()) {
            Player op = o.player();
            if (op == null) continue;
            int m = (int) Math.round(op.getLocation().distance(at));
            op.sendActionBar(Msg.mm("<acc>📍 " + who + " <mut>markiert eine Stelle <dim>(" + m + " m)"));
            op.playSound(op.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.7f, 1.4f);
        }
        marker.setViewRange(2f);
        marker.setSeeThrough(true);
        new org.bukkit.scheduler.BukkitRunnable() {
            int i;

            @Override
            public void run() {
                if (++i > 16 || !marker.isValid()) {
                    marker.remove();
                    cancel();
                    return;
                }
                at.getWorld().spawnParticle(Particle.END_ROD, at, 4, 0.05, 0.4, 0.05, 0.01);
            }
        }.runTaskTimer(plugin, 0L, 5L);
    }

    // ── Bestenliste in der Wartelobby ────────────────────────────────

    private void showLeaderboard() {
        clearLeaderboard();
        if (!plugin.getConfig().getBoolean("leaderboard.enabled", true)) return;
        Location spawn = map.spawn();
        if (spawn == null) return;
        org.bukkit.util.Vector dir = spawn.getDirection().setY(0);
        if (dir.lengthSquared() < 0.01) dir = new org.bukkit.util.Vector(0, 0, 1);
        Location at = spawn.clone().add(dir.normalize().multiply(3)).add(0, 2.4, 0);
        if (!at.getBlock().isPassable()) at = spawn.clone().add(0, 2.6, 0);
        StringBuilder sb = new StringBuilder("<acc><b>🏆 Bestenliste</b> <dim>– beste Runde\n");
        int i = 1;
        for (var e : plugin.stats().top(5)) {
            String medal = switch (i) {
                case 1 -> "<#FFD700>";
                case 2 -> "<#C0C0C0>";
                case 3 -> "<#CD7F32>";
                default -> "<mut>";
            };
            sb.append("\n").append(medal).append(i++).append(". <txt>").append(Msg.esc(e.name)).append(" <dim>– <blood>Runde ").append(e.bestRound)
                    .append(" <dim>· <ok>").append(e.wins).append(" Siege");
        }
        if (i == 1) sb.append("\n<mut>Noch keine Partien gespielt – sei der Erste!");
        TextDisplay t = text(at, sb.toString());
        t.setViewRange(1f);
        leaderboard.add(t);
    }

    private void clearLeaderboard() {
        for (Entity e : leaderboard) e.remove();
        leaderboard.clear();
    }

    private void resetPlayer(Player p) {
        pose(p, false);
        p.setGameMode(GameMode.ADVENTURE);
        p.getInventory().clear();
        p.getInventory().setArmorContents(null);
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        AttributeInstance mh = p.getAttribute(Attribute.MAX_HEALTH);
        if (mh != null) mh.setBaseValue(20);
        jump(p, true);
        p.setHealth(20);
        p.setFoodLevel(20);
        p.setSaturation(5);
        p.setFireTicks(0);
        p.setLevel(0);
        p.setExp(0);
        p.setFlying(false);
        p.setAllowFlight(false);
    }

    private void giveLobbyItems(Player p) {
        PlayerInventory inv = p.getInventory();
        inv.clear();
        inv.setItem(0, Items.tag(Items.icon("teammachine", Material.ZOMBIE_HEAD, "<pri><b>Partie einstellen",
                "<mut>Schwierigkeit, Thema & Wochen-Challenge", "<mut>Thema: alle stimmen ab"), "difficulty"));
        inv.setItem(8, Items.tag(Items.of(Material.RED_BED, "<bad><b>Verlassen", "<mut>Zurück zur Lobby"), "leave"));
        if (plugin.games().all().size() > 1)
            inv.setItem(1, Items.tag(Items.of(Material.COMPASS, "<pri><b>Map wählen", "<mut>Andere Partie beitreten", "<mut>oder bei vollen Partien zuschauen"), "maps"));
        if (orientation != null) inv.setItem(4, orientation.item());
        if (plugin.getConfig().getBoolean("solo.enabled", true))
            inv.setItem(6, Items.tag(Items.of(Material.TARGET, "<info><b>Solo-Übung", "<mut>Allein spielen & üben", "<mut>Eigene Solo-Statistik, keine Coins",
                    "", "<dim>Nur wenn du allein wartest"), "solo"));
        if (plugin.cosmetics().enabled())
            inv.setItem(7, Items.tag(Items.of(Material.NETHER_STAR, "<acc><b>Kosmetik", "<mut>Kill-Effekte & Schuss-Spuren", "<mut>für LobbySystem-Coins"), "cosmetics"));
    }

    // ── Ablauf ───────────────────────────────────────────────────────

    private void startCountdown() {
        state = State.COUNTDOWN;
        countdown = plugin.getConfig().getInt("game.countdown", 20);
    }

    /** Admin-Start (/zombies start) – auch unter der Mindestspielerzahl, z. B. zum Testen. */
    public void forceStart() {
        if ((state == State.WAITING || state == State.COUNTDOWN) && !players.isEmpty()) {
            forced = true;
            state = State.COUNTDOWN;
            countdown = Math.min(countdown <= 0 ? 5 : countdown, 5);
        }
    }

    private void start() {
        if (players.size() < minPlayers() && !forced) {
            state = State.WAITING;
            broadcast("<bad>Zu wenige Spieler – es geht erst ab " + minPlayers() + " Spielern los.");
            return;
        }
        forced = false;
        state = State.RUNNING;
        startedAt = System.currentTimeMillis();
        for (ZPlayer z : players.values()) {
            active(z);
            z.frag = plugin.getConfig().getInt("grenades.start", 2);
        }
        applyThemeVotes();
        closestSave = null;
        bossKiller = null;
        resetMap();
        spawnSecrets();   // erst nach resetMap – das räumt alte Artefakte weg
        clearLeaderboard();
        Location spawn = map.spawn();
        int startGold = plugin.getConfig().getInt("game.start-gold", 0)
                + (plugin.getConfig().getBoolean("easy-start.enabled", true) ? plugin.getConfig().getInt("easy-start.start-gold", 100) : 0);
        for (ZPlayer z : players.values()) {
            Player p = z.player();
            if (p == null) continue;
            z.gold = startGold;
            resetPlayer(p);
            p.teleport(spawn);
            renderInventory(z);
            p.showTitle(Title.title(Msg.mm(Msg.LOGO), Msg.mm("<mut>" + Msg.esc(map.display) + " <dim>·</dim> " + difficulty.color + difficulty.display),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(600))));
            for (String line : plugin.getConfig().getStringList("messages.start-tips")) p.sendMessage(Msg.mm(line));
        }
        nextRoundAt = Bukkit.getCurrentTick() + 20L * plugin.getConfig().getInt("game.first-round-delay", 10);
        if (players.size() < 3 && scale("mobs") < 1.0)
            broadcast("<mut>Nur " + players.size() + " Spieler – Wellen sind angepasst: <txt>" + Math.round(scale("mobs") * 100)
                    + " %</txt> Gegner, <txt>" + Math.round(scale("health") * 100) + " %</txt> Leben.");
        playSound(Sound.ENTITY_ZOMBIE_VILLAGER_CONVERTED, 0.8f);
        plugin.games().changed();
    }

    private void nextRound() {
        round++;
        dropsThisRound = 0;
        // Tote kommen zurück
        Location spawn = map.spawn();
        for (ZPlayer z : players.values()) {
            Player p = z.player();
            if (p == null) continue;
            if (z.state == ZPlayer.State.DEAD) {
                z.state = ZPlayer.State.ALIVE;
                removeCorpse(z);
                p.setSpectatorTarget(null);
                p.setGameMode(GameMode.ADVENTURE);
                p.teleport(spawn);
                p.setHealth(maxHealth(p));
                renderInventory(z);
                Msg.send(p, "<ok>Du bist zurück im Spiel!");
            }
            p.showTitle(Title.title(Msg.mm("<blood><b>Runde " + round), Msg.mm(round == maxRounds() && !endless() ? "<acc>Letzte Runde!" : "<mut>Überlebe!"),
                    Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1800), Duration.ofMillis(500))));
        }
        playSound(Sound.ENTITY_WITHER_SPAWN, 0.35f);
        atmosphere.roundStart(round);
        chooseSpecial();
        planSupply();
        lastAnnounced = false;
        if (special == Special.NONE && (round == 1 || ThreadLocalRandom.current().nextInt(3) == 0)) announce("round");
        if (weekly(Weekly.FINSTERNIS))
            for (ZPlayer z : players.values()) {
                Player p = z.player();
                if (p != null && z.alive()) p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 20 * 900, 0, false, false));
            }
        horde.startRound(round);
        nextRoundAt = 0;
    }

    private void chooseSpecial() {
        special = Special.NONE;
        var c = plugin.getConfig();
        if (!c.getBoolean("special-rounds.enabled", true) || round < c.getInt("special-rounds.from-round", 4)) return;
        if (round - lastSpecialRound < c.getInt("special-rounds.min-gap", 3)) return;
        boolean boss = false;
        for (var e : theme.wave(round, plugin.content().mobs())) {
            var t = plugin.content().mob(e.mob());
            if (t != null && t.boss) boss = true;
        }
        if (boss || ThreadLocalRandom.current().nextDouble() >= c.getDouble("special-rounds.chance", 0.25)) return;
        List<Special> pool = new ArrayList<>();
        for (Special sp : Special.values())
            if (sp != Special.NONE && c.getBoolean("special-rounds.types." + sp.name().toLowerCase(), true)) pool.add(sp);
        if (pool.isEmpty()) return;
        special = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        lastSpecialRound = round;
        for (ZPlayer z : players.values()) {
            Player p = z.player();
            if (p == null) continue;
            p.showTitle(Title.title(Msg.mm(special.title), Msg.mm(special.sub),
                    Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2600), Duration.ofMillis(600))));
            if (special == Special.NEBEL) p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS, 20 * 600, 0, false, false));
        }
        broadcast("<acc>✦ Sonderrunde: " + special.title + " <dim>– " + special.sub);
        announce("special");
        playSound(Sound.EVENT_RAID_HORN, 0.6f);
        if (special == Special.NEBEL) world().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, map.spawn(), 40, 8, 1, 8, 0.01);
    }

    /** Speedrun-Rekord pro Map: Teamzeit bis Runde 10/20/30 geschafft. */
    private void checkRecord() {
        if (solo || !plugin.getConfig().getBoolean("records.enabled", true)) return;
        if (round != 10 && round != 20 && round != 30) return;
        long secs = (System.currentTimeMillis() - startedAt) / 1000;
        List<String> names = new ArrayList<>();
        for (ZPlayer z : players.values()) names.add(z.name);
        long old = plugin.stats().recordTime(map.recordId(), round);
        String t = String.format("%d:%02d", secs / 60, secs % 60);
        if (plugin.stats().tryRecord(map.recordId(), round, secs, String.join(", ", names))) {
            broadcast("<acc><b>🏁 NEUER MAP-REKORD!</b> <mut>Runde " + round + " in <txt>" + t
                    + (old > 0 ? " <dim>(vorher " + String.format("%d:%02d", old / 60, old % 60) + ")" : ""));
            playSound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f);
        } else broadcast("<mut>⏱ Runde " + round + " in <txt>" + t + " <dim>– Rekord: " + String.format("%d:%02d", old / 60, old % 60));
    }

    // ── Versorgungsabwurf ────────────────────────────────────────────

    private long supplyAt, supplyLand, supplyExpires;
    private org.bukkit.entity.ItemDisplay supplyBox;
    private TextDisplay supplyLabel;
    private Location supplyLoc;
    private boolean supplyLanded;

    /** Zu Rundenbeginn: evtl. einen Abwurf einplanen. */
    private void planSupply() {
        clearSupply();
        var c = plugin.getConfig();
        if (!c.getBoolean("supply-drops.enabled", true) || round < c.getInt("supply-drops.from-round", 3)) return;
        if (ThreadLocalRandom.current().nextDouble() >= c.getDouble("supply-drops.chance", 0.3)) return;
        supplyAt = Bukkit.getCurrentTick() + 20L * ThreadLocalRandom.current().nextInt(15, 41);
    }

    private void tickSupply(long now) {
        World w = world();
        if (w == null) return;
        if (supplyAt > 0 && now >= supplyAt) {
            supplyAt = 0;
            dropSupply(w, now);
            return;
        }
        if (supplyBox == null || !supplyBox.isValid()) return;
        if (now < supplyLand) {
            w.spawnParticle(Particle.CLOUD, supplyBox.getLocation().add(0, 0.6, 0), 2, 0.15, 0.1, 0.15, 0.01);
            return;
        }
        if (!supplyLanded) {
            supplyLanded = true;
            w.spawnParticle(Particle.EXPLOSION, supplyLoc, 2, 0.3, 0.1, 0.3);
            w.playSound(supplyLoc, Sound.BLOCK_ANVIL_LAND, 0.8f, 0.7f);
        }
        if (now >= supplyExpires) {
            w.spawnParticle(Particle.POOF, supplyLoc.clone().add(0, 0.5, 0), 15, 0.3, 0.3, 0.3, 0.02);
            broadcast("<mut>📦 Der Versorgungsabwurf ist verschwunden.");
            clearSupply();
            return;
        }
        if (every(10))
            for (double y = 0.8; y < 7; y += 0.8) w.spawnParticle(Particle.END_ROD, supplyLoc.clone().add(0, y, 0), 1, 0.05, 0.05, 0.05, 0);
        for (ZPlayer z : alivePlayers()) {
            Player p = z.player();
            if (p != null && p.getWorld() == w && p.getLocation().distanceSquared(supplyLoc) < 3.2) {
                openSupply(z, p);
                return;
            }
        }
    }

    private void dropSupply(World w, long now) {
        List<Location> spots = new ArrayList<>();
        for (ZMap.Window win : map.windows.values()) {
            if (win.inside == null || !roomOpen(win.room)) continue;
            Location l = Loc.parse(w, win.inside);
            for (ZPlayer z : alivePlayers()) {
                Player p = z.player();
                double d = p == null || p.getWorld() != w ? 1e9 : p.getLocation().distanceSquared(l);
                if (d > 8 * 8 && d < 35 * 35) {
                    spots.add(l);
                    break;
                }
            }
        }
        if (spots.isEmpty()) return;
        supplyLoc = spots.get(ThreadLocalRandom.current().nextInt(spots.size()));
        String roomName = "?";
        for (ZMap.Window win : map.windows.values())
            if (win.inside != null && Loc.parse(w, win.inside).distanceSquared(supplyLoc) < 0.01 && map.rooms.get(win.room) != null)
                roomName = map.rooms.get(win.room).name;
        Location sky = supplyLoc.clone().add(0, 10, 0);
        supplyBox = w.spawn(sky, org.bukkit.entity.ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(Material.BARREL));
            d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(0, 0.4f, 0), new org.joml.AxisAngle4f(),
                    new org.joml.Vector3f(0.9f, 0.9f, 0.9f), new org.joml.AxisAngle4f()));
            d.setTeleportDuration(40);
            d.setPersistent(false);
            d.setGlowing(true);
            tagEntity(d);
        });
        supplyLabel = text(supplyLoc.clone().add(0, 1.6, 0), "<acc><b>📦 Versorgung</b>\n<mut>Hingehen zum Öffnen");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (supplyBox != null && supplyBox.isValid()) supplyBox.teleport(supplyLoc);
        }, 2L);
        supplyLand = now + 42;
        supplyLanded = false;
        supplyExpires = now + 20L * plugin.getConfig().getInt("supply-drops.seconds", 40);
        broadcast("<acc>📦 Versorgungsabwurf im Raum <txt>" + Msg.esc(roomName) + "</txt>! <mut>Holt ihn euch, bevor er verschwindet.");
        playSound(Sound.ITEM_ELYTRA_FLYING, 0.5f);
    }

    private void openSupply(ZPlayer z, Player p) {
        World w = world();
        int pick = ThreadLocalRandom.current().nextInt(4);
        String what;
        switch (pick) {
            case 0 -> {
                int g = (int) Math.round((100 + round * 15) * goldMultiplier());
                for (ZPlayer o : alivePlayers()) o.addGold(g);
                what = "<g>+" + g + " Gold</g> für alle";
            }
            case 1 -> {
                ammoSupply();
                what = "<info>volle Munition</info> für alle";
            }
            case 2 -> {
                activate(PowerUp.DOUBLEGOLD, z);
                what = "<g>Doppeltes Gold</g>";
            }
            default -> {
                activate(PowerUp.INSTAKILL, z);
                what = "<blood>Sofort-Tod</blood>";
            }
        }
        w.spawnParticle(Particle.TOTEM_OF_UNDYING, supplyLoc.clone().add(0, 1, 0), 40, 0.4, 0.6, 0.4, 0.3);
        w.playSound(supplyLoc, Sound.BLOCK_BARREL_OPEN, 1f, 1f);
        broadcast("<acc>📦 " + Msg.esc(p.getName()) + " hat die Versorgung geöffnet: " + what + "!");
        clearSupply();
    }

    private void clearSupply() {
        supplyAt = 0;
        if (supplyBox != null) supplyBox.remove();
        if (supplyLabel != null) supplyLabel.remove();
        supplyBox = null;
        supplyLabel = null;
    }

    // ── Anti-AFK ─────────────────────────────────────────────────────

    public void active(ZPlayer z) {
        z.lastActive = Bukkit.getCurrentTick();
        z.afkWarned = false;
    }

    private void checkAfk(long now) {
        if (!plugin.getConfig().getBoolean("afk.enabled", true) || solo) return;
        long warn = 20L * plugin.getConfig().getInt("afk.warn-seconds", 60);
        long kick = 20L * plugin.getConfig().getInt("afk.seconds", 90);
        for (ZPlayer z : new ArrayList<>(players.values())) {
            Player p = z.player();
            if (p == null || !z.alive()) continue;
            if (z.lastActive == 0) z.lastActive = now;
            long idle = now - z.lastActive;
            if (idle >= kick) {
                broadcast("<mut>💤 " + Msg.esc(z.name) + " war zu lange AFK und schaut jetzt zu.");
                z.lastActive = now;
                die(z, p);
                Msg.send(p, "<bad>Du warst AFK. <mut>Beweg dich – in der nächsten Runde bist du wieder dabei.");
            } else if (idle >= warn && !z.afkWarned) {
                z.afkWarned = true;
                p.showTitle(Title.title(Msg.mm("<bad><b>AFK?"), Msg.mm("<mut>Beweg dich, sonst wirst du Zuschauer"),
                        Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(3), Duration.ofMillis(500))));
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 0.5f);
            }
        }
    }

    private void clearSpecial() {
        if (special == Special.NEBEL)
            for (ZPlayer z : players.values()) {
                Player p = z.player();
                if (p != null) p.removePotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS);
            }
        special = Special.NONE;
    }

    /** Vom Horde-Manager aufgerufen, wenn alle Gegner der Runde besiegt sind. */
    void roundCleared() {
        if (state != State.RUNNING) return;
        clearSpecial();
        checkRecord();
        int coins = plugin.getConfig().getInt("rewards.round-gold", 0);
        if (coins > 0) for (ZPlayer z : alivePlayers()) z.addGold(coins);
        if (round >= maxRounds() && !endless()) {
            if (!plugin.getConfig().getBoolean("endless-after-win.enabled", true) || solo && !plugin.getConfig().getBoolean("endless-after-win.solo", true)) {
                end(true);
                return;
            }
            survivedAll = true;
            for (ZPlayer z : players.values()) {
                Player p = z.player();
                if (p != null) p.showTitle(Title.title(Msg.mm("<ok><b>GEWONNEN!"), Msg.mm("<acc>∞ Endlos-Modus – wie weit schafft ihr es?"),
                        Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(800))));
            }
            broadcast("<ok><b>Ihr habt alle " + round + " Runden überlebt!</b> <acc>∞ Endlos-Modus: <mut>Es geht weiter – der Sieg ist euch sicher.");
            playSound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f);
            nextRoundAt = Bukkit.getCurrentTick() + 20L * plugin.getConfig().getInt("game.round-break", 10) * 2;
            return;
        }
        broadcast("<ok>Runde " + round + " geschafft!" + (round + 1 == maxRounds() && !endless() ? " <acc>Nur noch eine Runde!" : ""));
        playSound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f);
        nextRoundAt = Bukkit.getCurrentTick() + 20L * plugin.getConfig().getInt("game.round-break", 10);
    }

    public void end(boolean winIn) {
        if (state == State.ENDING) return;
        boolean win = winIn || survivedAll;
        boolean wasRunning = state == State.RUNNING;
        state = State.ENDING;
        won = win;
        horde.clear();
        clearDrops();
        clearSupply();
        clearSecrets();
        fires.clear();
        countdown = plugin.getConfig().getInt("game.end-delay", 10);
        if (wasRunning) {
            long secs = (System.currentTimeMillis() - startedAt) / 1000;
            String time = String.format("%d:%02d", secs / 60, secs % 60);
            clearSpecial();
            // MVP: Kills, Schaden, Kopfschüsse, Wiederbelebungen – minus Zeit am Boden
            ZPlayer mvp = null;
            double best = -1;
            for (ZPlayer z : players.values()) {
                double sc = score(z);
                if (sc > best) {
                    best = sc;
                    mvp = z;
                }
            }
            if (players.size() < 2) mvp = null;
            Map<UUID, Integer> rewards = new HashMap<>();
            if (!solo) for (ZPlayer z : players.values()) {
                int c = plugin.lobbyBridge().reward(z, round, win);
                if (weekly && c > 0) {
                    int bonus = c / 2;
                    plugin.lobbyBridge().addCoins(z.id, z.name, bonus);
                    c += bonus;
                }
                rewards.put(z.id, c);
            }
            // Wochen-Bestenliste
            String weeklyLine = null;
            if (weekly && !solo) {
                Weekly wk = Weekly.current();
                String key = "weekly." + Weekly.weekKey() + "." + map.recordId();
                long weekBest = plugin.stats().recordTime(key, 0);
                if (round > weekBest) {
                    List<String> names = new ArrayList<>();
                    for (ZPlayer z : players.values()) names.add(z.name);
                    plugin.stats().tryRecordMax(key, round, String.join(", ", names));
                    weeklyLine = "<acc>🏆 Neue Wochen-Bestleistung (" + wk.display + "): <txt>Runde " + round;
                } else weeklyLine = "<mut>🏆 Wochen-Bestleistung (" + wk.display + "): <txt>Runde " + weekBest + " <dim>von " + Msg.esc(plugin.stats().recordTeam(key, 0));
            }
            Map<UUID, de.crafterteam.zombies.stats.Stats.Entry> before = new HashMap<>();
            for (ZPlayer z : players.values()) before.put(z.id, plugin.stats().record(z, round, win, true, solo, z == mvp));
            for (ZPlayer z : disconnected.values()) plugin.stats().record(z, round, false, false, solo, false);
            // Turnier-System: Platzierung nach Leistung (wie MVP-Wertung), Kills, Wiederbelebungen als Ziel
            if (de.crafterteam.zombies.util.TurnierHook.active()) {
                List<ZPlayer> ranked = new ArrayList<>(players.values());
                ranked.sort((a, b) -> Double.compare(score(b), score(a)));
                de.crafterteam.zombies.util.TurnierHook.Result report = de.crafterteam.zombies.util.TurnierHook.result("zombies");
                for (int i = 0; i < ranked.size(); i++) report.add(ranked.get(i).id, ranked.get(i).name, i + 1, ranked.get(i).kills, ranked.get(i).revives);
                for (ZPlayer z : disconnected.values()) report.add(z.id, z.name, ranked.size() + 1, z.kills, z.revives);
                report.send();
            }
            // Zombies-Level: XP für Kills, Kopfschüsse, Wiederbelebungen, Runden und Sieg (Solo: halbe XP)
            Map<UUID, long[]> xpInfo = new HashMap<>();
            if (plugin.getConfig().getBoolean("levels.enabled", true)) for (ZPlayer z : players.values()) {
                long xp = z.kills + z.headshotKills + z.revives * 10L + round * 5L + (win ? 200 : 0) + (z == mvp ? 50 : 0);
                if (solo) xp /= 2;
                int up = plugin.stats().addXp(z.id, z.name, xp);
                int lvl = plugin.stats().level(z.id);
                if (up > 0 && !solo) {
                    int coins = 0;
                    for (int l = lvl - up + 1; l <= lvl; l++) coins += plugin.getConfig().getInt("levels.coins-per-level", 20) * l;
                    plugin.lobbyBridge().addCoins(z.id, z.name, coins);
                    xpInfo.put(z.id, new long[]{xp, up, lvl, coins});
                } else xpInfo.put(z.id, new long[]{xp, up, lvl, 0});
            }
            Map<UUID, List<String>> progressLines = new HashMap<>();
            for (ZPlayer z : players.values()) {
                List<String> pl = new ArrayList<>(plugin.progress().afterGame(new de.crafterteam.zombies.progress.Progress.GameResult(z, round, win, z == mvp, solo, map.id)));
                long[] xi = xpInfo.get(z.id);
                if (xi != null && !solo) pl.addAll(plugin.progress().addSeason(z, xi[0]));
                progressLines.put(z.id, pl);
            }
            announce(win ? "win" : "lose");
            for (ZPlayer z : players.values()) {
                Player p = z.player();
                int reward = rewards.getOrDefault(z.id, 0);
                if (p == null) continue;
                p.showTitle(Title.title(Msg.mm(win ? "<ok><b>GEWONNEN!" : "<blood><b>GAME OVER"),
                        Msg.mm("<mut>Runde <txt>" + round + " <dim>·</dim> <mut>" + time + (z == mvp ? " <dim>·</dim> <acc>★ MVP" : "")),
                        Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(800))));
                p.sendMessage(Msg.mm("<dim>────────── " + Msg.LOGO + (solo ? " <info>Solo-Übung" : "") + " <dim>──────────"));
                p.sendMessage(Msg.mm(win ? "  <ok>" + (survivedAll ? "Gewonnen – im Endlos-Modus bis Runde " + round + " gekommen!" : "Ihr habt alle " + round + " Runden überlebt!") + " <dim>(" + time + ")"
                        : "  <bad>" + (solo ? "Du bist" : "Ihr seid") + " in Runde " + round + " gefallen. <dim>(" + time + ")"));
                p.sendMessage(Component.empty());
                List<ZPlayer> sorted = new ArrayList<>(players.values());
                sorted.sort((x, y) -> Double.compare(score(y), score(x)));
                for (ZPlayer o : sorted) {
                    String hover = "<txt><b>" + Msg.esc(o.name) + "</b><newline><mut>Kills: <txt>" + o.kills + " <dim>(" + o.headshotKills + " per Kopfschuss)"
                            + "<newline><mut>Schaden: <txt>" + Msg.num(Math.round(o.damage))
                            + "<newline><mut>Kopfschuss-Treffer: <txt>" + o.headshots
                            + "<newline><mut>Beste Kill-Serie: <txt>" + o.bestCombo
                            + "<newline><mut>Wiederbelebt: <txt>" + o.revives + " <dim>· <mut>Am Boden: <txt>" + o.downs
                            + "<newline><mut>Gold verdient: <g>" + Msg.num(o.goldTotal) + " <dim>· <mut>ausgegeben: <g>" + Msg.num(Math.max(0, o.goldTotal - o.gold));
                    p.sendMessage(Msg.mm("  " + (o == mvp ? "<acc>★ " : "<dim>• ") + "<hover:show_text:'" + hover.replace("'", "") + "'>"
                            + (o.player() != null ? plugin.ranks().coloredName(o.player()) : "<txt>" + Msg.esc(o.name))
                            + "</hover> <dim>» <txt>" + o.kills + " <mut>Kills · <txt>" + Msg.num(Math.round(o.damage)) + " <mut>Schaden · <txt>"
                            + o.headshots + " <mut>✦ · <txt>" + o.revives + " <mut>✚"));
                }
                p.sendMessage(Msg.mm("  <dim>(Maus über einen Namen für Details)"));
                List<String> hl = highlights();
                if (!hl.isEmpty()) {
                    p.sendMessage(Msg.mm("  <acc><b>Highlights</b>"));
                    for (String h : hl) p.sendMessage(Msg.mm("   <acc>" + h));
                }
                var b = before.get(z.id);
                if (b != null) {
                    List<String> rec = new ArrayList<>();
                    if (solo) {
                        if (round > b.soloBestRound && b.soloGames > 0) rec.add("Solo-Bestrunde (" + round + ")");
                    } else {
                        if (round > b.bestRound && b.games > 0) rec.add("beste Runde (" + round + ")");
                        if (z.kills > b.bestKills && b.games > 0) rec.add("meiste Kills (" + z.kills + ")");
                    }
                    if (!rec.isEmpty()) {
                        p.sendMessage(Msg.mm("  <acc>🏆 Neuer Rekord: <txt>" + String.join(", ", rec)));
                        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.2f);
                    }
                }
                if (z == mvp) p.sendMessage(Msg.mm("  <acc>★ Du bist MVP dieser Partie!"));
                long[] xi = xpInfo.get(z.id);
                if (xi != null) {
                    long have = de.crafterteam.zombies.stats.Stats.progress(plugin.stats().get(z.id).xp);
                    long need = de.crafterteam.zombies.stats.Stats.need((int) xi[2]);
                    p.sendMessage(Msg.mm("  <info>+" + xi[0] + " XP <dim>· <mut>Level <txt>" + xi[2] + " " + Msg.bar(have, need, 12, "info", "dim") + " <dim>" + have + "/" + need));
                    if (xi[1] > 0) {
                        p.sendMessage(Msg.mm("  <acc><b>⬆ LEVEL " + xi[2] + "!</b>" + (xi[3] > 0 ? " <acc>+" + xi[3] + " Coins" : "")));
                        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1f);
                    }
                }
                if (reward > 0) p.sendMessage(Msg.mm("  <acc>+" + reward + " Coins" + (weekly ? " <dim>(inkl. +50 % Wochen-Challenge)" : "")));
                if (weeklyLine != null) p.sendMessage(Msg.mm("  " + weeklyLine));
                plugin.progress().notify(p, progressLines.getOrDefault(z.id, List.of()));
                if (solo) p.sendMessage(Msg.mm("  <mut>Übungsmodus – keine Coins. Solo-Statistik: <pri>/stats"));
                p.sendMessage(Msg.mm("<dim>──────────────────────────────"));
                if (z.state != ZPlayer.State.ALIVE) {
                    z.state = ZPlayer.State.ALIVE;
                    if (z.downedLabel != null) z.downedLabel.remove();
                    removeCorpse(z);
                    p.setSpectatorTarget(null);
                    pose(p, false);
                    jump(p, true);
                    p.removePotionEffect(PotionEffectType.SLOWNESS);
                    p.removePotionEffect(PotionEffectType.DARKNESS);
                    p.setGameMode(GameMode.ADVENTURE);
                    p.teleport(map.spawn());
                }
                p.getInventory().clear();
            }
            disconnected.clear();
            disconnectedAt.clear();
            plugin.stats().saveAsync();
            if (!solo) plugin.lobbyBridge().pushStats(players.values());
            playSound(win ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_WITHER_DEATH, 0.7f);
        }
        plugin.games().changed();
    }

    private void finish() {
        List<Player> list = new ArrayList<>();
        for (ZPlayer z : players.values()) if (z.player() != null) list.add(z.player());
        for (Player p : list) leave(p, true);
        players.clear();
        for (UUID id : new ArrayList<>(spectators)) {
            Player p = Bukkit.getPlayer(id);
            spectators.remove(id);
            if (p != null) {
                p.hideBossBar(bar);
                p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
                resetPlayer(p);
                list.add(p);
            }
        }
        resetMap();
        state = State.WAITING;
        forced = false;
        solo = false;
        survivedAll = false;
        weekly = false;
        theme = mapTheme;
        difficulty = Difficulty.NORMAL;
        special = Special.NONE;
        lastSpecialRound = -99;
        bar.name(Component.empty());
        for (Player p : list) plugin.network().afterGame(p);
        plugin.games().changed();
    }

    public void shutdown() {
        for (ZPlayer z : new ArrayList<>(players.values())) {
            Player p = z.player();
            if (p != null) leave(p, true);
        }
        for (UUID id : new ArrayList<>(spectators)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) unspectate(p);
        }
        spectators.clear();
        horde.clear();
        clearDrops();
        clearSupply();
        clearSecrets();
        World w = world();
        if (w != null) {
            for (ZMap.Door d : map.doors.values()) for (ZMap.SavedBlock b : d.blocks) b.restore(w);
            for (ZMap.Window win : map.windows.values()) for (ZMap.SavedBlock b : win.blocks) b.restore(w);
        }
        for (Entity e : holograms) e.remove();
        holograms.clear();
        clearLeaderboard();
        if (task != null) task.cancel();
    }

    // ── Takt (alle 5 Ticks) ──────────────────────────────────────────

    private void tick() {
        tickCount++;
        long now = Bukkit.getCurrentTick();
        switch (state) {
            case WAITING -> {
                if (tickCount % 4 == 0) for (ZPlayer z : players.values()) {
                    Player p = z.player();
                    if (p != null) p.sendActionBar(Msg.mm("<mut>Warte auf Spieler <dim>(<txt>" + players.size() + "/" + minPlayers() + "<dim>) <mut>– Start ab <txt>" + minPlayers() + " Spielern"));
                }
            }
            case COUNTDOWN -> {
                if (tickCount % 4 != 0) break;
                if (countdown <= 0) {
                    start();
                    break;
                }
                if (countdown <= 5 || countdown % 10 == 0) {
                    for (ZPlayer z : players.values()) {
                        Player p = z.player();
                        if (p == null) continue;
                        p.showTitle(Title.title(Msg.mm("<pri><b>" + countdown), Msg.mm("<mut>" + Msg.esc(map.display)),
                                Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ZERO)));
                        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1.2f);
                    }
                }
                for (ZPlayer z : players.values()) {
                    Player p = z.player();
                    if (p != null) p.sendActionBar(Msg.mm("<mut>Start in <pri>" + countdown + "s <dim>· " + difficulty.color + difficulty.display));
                }
                countdown--;
            }
            case RUNNING -> {
                if (tickCount % 20 == 0) expireDisconnected();
                if (nextRoundAt > 0 && now >= nextRoundAt) nextRound();
                horde.tick(now);
                if (state != State.RUNNING) break;
                tickPlayers(now);
                tickDrops(now);
                tickSupply(now);
                tickTraps(now);
                tickFires(now);
                tickSecrets(now);
                if (every(20)) checkAfk(now);
                tickLucky(now);
            }
            case ENDING -> {
                if (tickCount % 4 == 0 && --countdown <= 0) finish();
            }
        }
        if (tickCount % 4 == 0) {
            updateDisplay();
            atmosphere.tick(state == State.RUNNING, state == State.RUNNING && horde.boss() != null);
            if (state == State.RUNNING) keepSpectatorsNear();
        }
    }

    private void tickPlayers(long now) {
        List<ZPlayer> alive = alivePlayers();
        for (ZPlayer z : players.values()) {
            Player p = z.player();
            if (p == null) continue;
            if (p.getFoodLevel() < 20) p.setFoodLevel(20);
            if (z.state == ZPlayer.State.DOWNED) {
                tickDowned(z, p, alive, now);
                continue;
            }
            if (z.state != ZPlayer.State.ALIVE) continue;
            if (z.perks.contains(Perk.TEMPO)) p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 0, true, false, true));
            plugin.combat().aimZoom(z, p);
            // Fenster reparieren
            if (p.isSneaking()) repair(z, p);
            else repairProgress.remove(z.id);
            plugin.combat().updateAmmo(z, p);
        }
        if (alive.isEmpty() && !players.isEmpty()) end(false);
    }

    private void tickDowned(ZPlayer z, Player p, List<ZPlayer> alive, long now) {
        ZPlayer helper = null;
        for (ZPlayer a : alive) {
            Player ap = a.player();
            if (ap != null && ap.isSneaking() && ap.getWorld() == p.getWorld() && ap.getLocation().distanceSquared(p.getLocation()) < 6.25) {
                helper = a;
                break;
            }
        }
        int needed = helper != null && helper.perks.contains(Perk.SCHNELLBELEBUNG)
                ? plugin.getConfig().getInt("game.revive-ticks-fast", 10) : plugin.getConfig().getInt("game.revive-ticks", 30);
        if (helper == null) {
            z.reviveProgress = 0;
            z.reviver = null;
        } else {
            if (!helper.id.equals(z.reviver)) z.reviveProgress = 0;
            z.reviver = helper.id;
            z.reviveProgress += 5;
            Player hp = helper.player();
            if (hp != null) hp.sendActionBar(Msg.mm("<ok>Belebe " + Msg.esc(z.name) + " " + Msg.bar(z.reviveProgress, needed, 20, "ok", "dim")));
            if (z.reviveProgress >= needed) {
                revive(z, helper);
                return;
            }
        }
        long left = Math.max(0, (z.downedUntil - now) / 20);
        if (z.downedLabel != null) {
            z.downedLabel.teleport(p.getLocation().add(0, 1.0, 0));
            z.downedLabel.text(Msg.mm("<blood><b>AM BODEN</b>\n<txt>" + left + "s " + (helper != null ? Msg.bar(z.reviveProgress, needed, 10, "ok", "dim") : "<mut>Ducken zum Beleben")));
        }
        p.sendActionBar(Msg.mm("<blood>Du liegst am Boden! <mut>Noch <txt>" + left + "s <mut>– ein Mitspieler muss dich beleben"));
        if (now >= z.downedUntil) die(z, p);
    }

    // ── Am Boden / Tod / Beleben ─────────────────────────────────────

    public void down(ZPlayer z, Player p) {
        if (z.state != ZPlayer.State.ALIVE) return;
        if (z.totem) {
            // Schutzengel: sofort wieder auf die Beine
            z.totem = false;
            p.setHealth(Math.max(1, maxHealth(p) * 0.6));
            p.setFireTicks(0);
            z.safeUntil = Bukkit.getCurrentTick() + 40;   // 2 s Schutz, sonst fällt man direkt wieder
            p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1, 0), 60, 0.4, 0.8, 0.4, 0.4);
            p.playSound(p.getLocation(), Sound.ITEM_TOTEM_USE, 0.8f, 1f);
            broadcast("<ok>👼 Der Schutzengel hat " + Msg.esc(z.name) + " gerettet!");
            return;
        }
        z.state = ZPlayer.State.DOWNED;
        z.downs++;
        z.reviveProgress = 0;
        z.downedUntil = Bukkit.getCurrentTick() + 20L * plugin.getConfig().getInt("game.bleed-out-seconds", 30);
        p.setHealth(Math.min(maxHealth(p), 1));
        p.setFireTicks(0);
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20 * 60, 4, true, false, false));
        p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 20 * 60, 0, true, false, false));
        jump(p, false);
        pose(p, true);
        z.downedLabel = text(p.getLocation().add(0, 1.0, 0), "<blood><b>AM BODEN");
        plugin.cosmetics().deathEffect(p, p.getLocation());
        broadcast("<blood>" + Msg.esc(z.name) + " liegt am Boden! <mut>Ducke dich neben ihm, um ihn zu beleben.");
        playSound(Sound.ENTITY_PLAYER_HURT_ON_FIRE, 1f);
        horde.retarget();
        if (alivePlayers().isEmpty()) end(false);
    }

    private void revive(ZPlayer z, ZPlayer helper) {
        Player p = z.player();
        z.state = ZPlayer.State.ALIVE;
        z.reviveProgress = 0;
        if (z.downedLabel != null) z.downedLabel.remove();
        z.downedLabel = null;
        helper.revives++;
        long leftTicks = z.downedUntil - Bukkit.getCurrentTick();
        if (leftTicks >= 0 && (closestSave == null || leftTicks < closestSaveTicks)) {
            closestSaveTicks = leftTicks;
            closestSave = helper.name + " rettet " + z.name + " " + String.format("%.1f", leftTicks / 20.0) + " s vor dem Tod";
        }
        if (p != null) {
            p.removePotionEffect(PotionEffectType.SLOWNESS);
            p.removePotionEffect(PotionEffectType.DARKNESS);
            jump(p, true);
            pose(p, false);
            p.setHealth(Math.max(1, maxHealth(p) * 0.5));
            z.safeUntil = Bukkit.getCurrentTick() + 40;
            Msg.send(p, "<ok>Du wurdest von " + Msg.esc(helper.name) + " belebt!");
        }
        broadcast("<ok>" + Msg.esc(helper.name) + " hat " + Msg.esc(z.name) + " belebt.");
    }

    /** Volle Wiederbelebung (Team-Maschine): Am-Boden & Tote stehen wieder auf. */
    public void reviveAll() {
        Location spawn = map.spawn();
        for (ZPlayer z : players.values()) {
            Player p = z.player();
            if (p == null || z.state == ZPlayer.State.ALIVE) continue;
            boolean dead = z.state == ZPlayer.State.DEAD;
            z.state = ZPlayer.State.ALIVE;
            if (z.downedLabel != null) z.downedLabel.remove();
            z.downedLabel = null;
            p.removePotionEffect(PotionEffectType.SLOWNESS);
            p.removePotionEffect(PotionEffectType.DARKNESS);
            jump(p, true);
            pose(p, false);
            removeCorpse(z);
            p.setSpectatorTarget(null);
            p.setGameMode(GameMode.ADVENTURE);
            if (dead) {
                p.teleport(spawn);
                renderInventory(z);
            }
            p.setHealth(maxHealth(p));
        }
    }

    private void die(ZPlayer z, Player p) {
        z.state = ZPlayer.State.DEAD;
        z.deaths++;
        if (z.downedLabel != null) z.downedLabel.remove();
        z.downedLabel = null;
        z.perks.clear();
        AttributeInstance mh = p.getAttribute(Attribute.MAX_HEALTH);
        if (mh != null) mh.setBaseValue(20);
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        jump(p, true);
        pose(p, false);
        spawnCorpse(z, p);
        p.setGameMode(GameMode.SPECTATOR);
        broadcast("<blood>☠ " + Msg.esc(z.name) + " ist gestorben. <mut>Kommt nächste Runde zurück.");
        playSound(Sound.ENTITY_WITHER_HURT, 0.6f);
        if (alivePlayers().isEmpty()) {
            end(false);
            return;
        }
        // Kamera zu einem Mitspieler + Teleport-Knöpfe
        List<ZPlayer> alive = alivePlayers();
        Player follow = alive.get(0).player();
        if (follow != null) {
            p.teleport(follow.getLocation());
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && p.getGameMode() == GameMode.SPECTATOR && follow.isOnline()) p.setSpectatorTarget(follow);
            }, 5L);
        }
        Msg.send(p, "<mut>Du schaust zu, bis die nächste Runde beginnt. <dim>Shift = freie Kamera");
        sendTeleportButtons(p);
    }

    /** Klickbare Teleport-/Folgen-Knöpfe für Tote und Zuschauer. */
    public void sendTeleportButtons(Player p) {
        StringBuilder b = new StringBuilder("<mut>Teleport: ");
        int n = 0;
        for (ZPlayer o : players.values()) {
            Player op = o.player();
            if (op == null || op == p || !o.alive()) continue;
            String name = Msg.esc(op.getName());
            b.append("<click:run_command:'/zombies tp ").append(op.getName()).append("'><hover:show_text:'<mut>Zu ").append(name)
                    .append(" teleportieren'><pri>[").append(name).append("]</pri></hover></click> ")
                    .append("<click:run_command:'/zombies tp ").append(op.getName()).append(" folgen'><hover:show_text:'<mut>Aus Sicht von ")
                    .append(name).append(" zuschauen'><dim>[👁]</dim></hover></click>  ");
            n++;
        }
        if (n > 0) Msg.send(p, b.toString());
    }

    /** /zombies tp <spieler> [folgen] – für Tote und Zuschauer dieser Partie. */
    public boolean spectatorTeleport(Player p, String name, boolean follow) {
        ZPlayer self = zp(p);
        boolean allowed = isSpectator(p) || (self != null && self.state == ZPlayer.State.DEAD);
        if (!allowed) {
            Msg.send(p, "<bad>Teleportieren geht nur als Zuschauer oder wenn du tot bist.");
            return false;
        }
        Player t = Bukkit.getPlayerExact(name);
        ZPlayer tz = t == null ? null : zp(t);
        if (tz == null || t == p) {
            Msg.send(p, "<bad>Dieser Spieler ist nicht in deiner Partie.");
            sendTeleportButtons(p);
            return false;
        }
        p.setSpectatorTarget(null);
        p.teleport(t.getLocation());
        if (follow) Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && p.getGameMode() == GameMode.SPECTATOR && t.isOnline()) p.setSpectatorTarget(t);
        }, 3L);
        p.sendActionBar(Msg.mm("<mut>" + (follow ? "Du schaust mit " : "Bei ") + "<txt>" + Msg.esc(t.getName()) + (follow ? " <dim>(Shift = loslassen)" : "")));
        return true;
    }

    /** Tote/Zuschauer nicht zu weit weg fliegen lassen. */
    private void keepSpectatorsNear() {
        List<Player> watchers = new ArrayList<>();
        for (ZPlayer z : players.values()) if (z.state == ZPlayer.State.DEAD && z.player() != null) watchers.add(z.player());
        for (UUID id : spectators) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) watchers.add(p);
        }
        if (watchers.isEmpty()) return;
        double max = plugin.getConfig().getDouble("game.spectator-range", 70);
        List<ZPlayer> alive = alivePlayers();
        for (Player p : watchers) {
            if (p.getSpectatorTarget() != null) continue;
            Player near = null;
            double best = Double.MAX_VALUE;
            for (ZPlayer o : alive) {
                Player op = o.player();
                if (op == null || op.getWorld() != p.getWorld()) continue;
                double d = op.getLocation().distanceSquared(p.getLocation());
                if (d < best) {
                    best = d;
                    near = op;
                }
            }
            if (near != null && best > max * max) {
                p.teleport(near.getLocation().add(0, 2, 0));
                p.sendActionBar(Msg.mm("<mut>Zu weit weg – zurück bei <txt>" + Msg.esc(near.getName())));
            } else if (near == null && p.getWorld() != world() && map.spawn() != null) p.teleport(map.spawn());
        }
    }

    /** Liegen (Kriechen) oder normal stehen. */
    private static void pose(Player p, boolean lying) {
        try {
            if (lying) p.setPose(org.bukkit.entity.Pose.SWIMMING, true);
            else p.setPose(org.bukkit.entity.Pose.STANDING, false);
        } catch (Throwable ignored) {
            // ältere Server ohne festgelegte Posen
        }
    }

    /** Leiche (Mannequin mit Skin) am Todesort – verschwindet, wenn der Spieler zurückkommt. */
    private void spawnCorpse(ZPlayer z, Player p) {
        removeCorpse(z);
        if (!plugin.getConfig().getBoolean("game.corpses", true)) return;
        try {
            Location l = p.getLocation();
            l.setPitch(0);
            z.corpse = l.getWorld().spawn(l, org.bukkit.entity.Mannequin.class, m -> {
                m.setProfile(io.papermc.paper.datacomponent.item.ResolvableProfile.resolvableProfile(p.getPlayerProfile()));
                m.setImmovable(true);
                m.setInvulnerable(true);
                m.setSilent(true);
                m.setPersistent(false);
                m.setPose(org.bukkit.entity.Pose.SWIMMING, true);
                m.setDescription(Msg.mm("<blood>☠ " + Msg.esc(p.getName())));
                ItemStack hat = plugin.cosmetics().hat(p);
                if (hat != null) m.getEquipment().setHelmet(hat);
                tagEntity(m);
            });
        } catch (Throwable t) {
            plugin.getLogger().fine("Leiche nicht möglich: " + t.getMessage());
        }
    }

    private static void removeCorpse(ZPlayer z) {
        if (z.corpse != null) {
            z.corpse.remove();
            z.corpse = null;
        }
    }

    private static void jump(Player p, boolean normal) {
        AttributeInstance a = p.getAttribute(Attribute.JUMP_STRENGTH);
        if (a != null) a.setBaseValue(normal ? 0.42 : 0);
    }

    public double maxHealth(Player p) {
        AttributeInstance a = p.getAttribute(Attribute.MAX_HEALTH);
        return a == null ? 20 : a.getValue();
    }

    // ── Fenster ──────────────────────────────────────────────────────

    /** Gegner reißt eine Planke heraus. @return verbleibende Stufen */
    public int breakWindow(ZMap.Window w) {
        int stage = windowStage(w);
        if (stage <= 0) return 0;
        World world = world();
        ZMap.SavedBlock b = w.blocks.get(w.blocks.size() - stage);
        Block block = b.block(world);
        world.spawnParticle(Particle.BLOCK, block.getLocation().add(0.5, 0.5, 0.5), 12, 0.3, 0.3, 0.3, block.getBlockData());
        world.playSound(block.getLocation(), Sound.ENTITY_ZOMBIE_ATTACK_WOODEN_DOOR, 0.7f, 1f);
        block.setType(Material.AIR, false);
        windowStage.put(w.id, stage - 1);
        return stage - 1;
    }

    private boolean repairOne(ZMap.Window w) {
        int stage = windowStage(w);
        if (stage >= w.blocks.size()) return false;
        ZMap.SavedBlock b = w.blocks.get(w.blocks.size() - stage - 1);
        b.restore(world());
        windowStage.put(w.id, stage + 1);
        world().playSound(b.block(world()).getLocation(), Sound.BLOCK_WOOD_PLACE, 0.8f, 1f);
        return true;
    }

    private void repair(ZPlayer z, Player p) {
        World w = world();
        ZMap.Window best = null;
        double bestD = 9;
        for (ZMap.Window win : map.windows.values()) {
            if (!openRooms.contains(win.room) || windowStage(win) >= win.blocks.size()) continue;
            Location in = Loc.parse(w, win.inside);
            Location c = win.center(w);
            double d = Math.min(in == null ? 99 : in.distanceSquared(p.getLocation()), c.distanceSquared(p.getLocation()));
            if (d < bestD) {
                bestD = d;
                best = win;
            }
        }
        if (best == null) {
            repairProgress.remove(z.id);
            return;
        }
        if (horde.attackingWindow(best)) {
            p.sendActionBar(Msg.mm("<bad>Ein Gegner reißt gerade an diesem Fenster!"));
            repairProgress.remove(z.id);
            return;
        }
        int prog = repairProgress.merge(z.id, 5, Integer::sum);
        int needed = plugin.getConfig().getInt("game.repair-ticks", 15);
        p.sendActionBar(Msg.mm("<acc>Reparieren " + Msg.bar(prog, needed, 15, "acc", "dim")));
        if (prog >= needed) {
            repairProgress.put(z.id, 0);
            if (repairOne(best)) {
                int g = (int) (plugin.getConfig().getInt("game.repair-gold", 10) * goldMultiplier());
                z.addGold(g);
                p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.6f);
                p.sendActionBar(Msg.mm("<g>+" + g + " Gold <mut>(Fenster repariert)"));
            }
        }
    }

    public void repairAllWindows() {
        for (ZMap.Window w : map.windows.values()) while (repairOne(w)) {
            // alle Stufen
        }
    }

    // ── Türen ────────────────────────────────────────────────────────

    public boolean tryDoor(ZPlayer z, Player p, ZMap.Door d) {
        if (openDoors.contains(d.id)) return false;
        if (z.gold < d.price) {
            notEnough(p, d.price - z.gold);
            return true;
        }
        z.gold -= d.price;
        z.doorsOpened++;
        openDoors.add(d.id);
        World w = world();
        for (ZMap.SavedBlock b : d.blocks) {
            Block block = b.block(w);
            w.spawnParticle(Particle.BLOCK, block.getLocation().add(0.5, 0.5, 0.5), 6, 0.3, 0.3, 0.3, block.getBlockData());
            block.setType(Material.AIR, false);
        }
        java.util.List<Entity> holo = doorHolos.remove(d.id);
        if (holo != null) for (Entity h : holo) h.remove();
        w.playSound(d.center(w), Sound.BLOCK_IRON_DOOR_OPEN, 1f, 0.7f);
        String newRoom = openRooms.contains(d.roomA) ? d.roomB : d.roomA;
        openRooms.add(d.roomA);
        openRooms.add(d.roomB);
        ZMap.Room r = map.rooms.get(newRoom);
        broadcast("<txt>" + Msg.esc(z.name) + " <mut>hat <pri>" + Msg.esc(r == null ? newRoom : r.name) + " <mut>geöffnet.");
        horde.roomOpened(newRoom);
        return true;
    }

    // ── Aufzüge ──────────────────────────────────────────────────────

    private final Map<String, Long> elevatorBusy = new HashMap<>();

    /** @return Aufzug-Haltestelle an diesem Block (Tür oder Knopf daneben) oder null */
    public Object[] elevatorAt(Block b) {
        for (ZMap.Elevator e : map.elevators.values())
            for (ZMap.Stop st : e.stops) {
                if (st.isDoor(b)) return new Object[]{e, st};
                String n = b.getType().name();
                if (n.endsWith("_BUTTON") && b.getLocation().toVector().distance(st.door) < 2.6) return new Object[]{e, st};
            }
        return null;
    }

    public void useElevator(ZPlayer z, Player p, ZMap.Elevator e, ZMap.Stop from) {
        long now = Bukkit.getCurrentTick();
        if (elevatorBusy.getOrDefault(e.id, 0L) > now) {
            p.sendActionBar(Msg.mm("<mut>Der Aufzug fährt gerade …"));
            return;
        }
        if (!openRooms.contains(from.room)) {
            p.sendActionBar(Msg.mm("<bad>Öffne zuerst " + roomName(from.room) + "."));
            return;
        }
        // nächste erreichbare Haltestelle
        ZMap.Stop to = null;
        int i = e.stops.indexOf(from);
        for (int k = 1; k < e.stops.size(); k++) {
            ZMap.Stop cand = e.stops.get((i + k) % e.stops.size());
            if (openRooms.contains(cand.room)) {
                to = cand;
                break;
            }
        }
        if (to == null) {
            ZMap.Stop next = e.stops.get((i + 1) % e.stops.size());
            p.sendActionBar(Msg.mm("<bad>Gesperrt – <txt>" + roomName(next.room) + "</txt> ist noch nicht geöffnet."));
            p.playSound(p.getLocation(), Sound.BLOCK_IRON_DOOR_CLOSE, 0.7f, 0.8f);
            return;
        }
        World w = world();
        Location start = Loc.parse(w, from.stand), target = Loc.parse(w, to.stand);
        if (start == null || target == null) return;
        int ticks = plugin.getConfig().getInt("elevators.travel-ticks", 40);
        elevatorBusy.put(e.id, now + ticks + 20);
        java.util.List<Player> riders = new ArrayList<>();
        for (ZPlayer o : players.values()) {
            Player op = o.player();
            if (op != null && o.state != ZPlayer.State.DEAD && op.getWorld() == w && op.getLocation().distanceSquared(start) < 9) riders.add(op);
        }
        w.playSound(start, Sound.BLOCK_IRON_DOOR_OPEN, 1f, 0.8f);
        w.playSound(start, Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1.4f);
        for (Player r : riders) {
            r.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 4, true, false, false));
            r.sendActionBar(Msg.mm("<info>⇅ " + Msg.esc(e.name) + " <mut>fährt nach <txt>" + Msg.esc(to.name) + "</txt> …"));
            r.playSound(r.getLocation(), Sound.ENTITY_MINECART_RIDING, 0.6f, 0.7f);
        }
        ZMap.Stop dest = to;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (state != State.RUNNING) return;
            for (Player r : riders) {
                if (!r.isOnline() || zp(r) == null) continue;
                r.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 25, 0, true, false, false));
                r.teleport(target.clone().add(randomOffset(0.3)));
                r.stopSound(Sound.ENTITY_MINECART_RIDING);
                r.playSound(target, Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1.6f);
                r.sendActionBar(Msg.mm("<ok>" + Msg.esc(dest.name)));
            }
            w.playSound(target, Sound.BLOCK_IRON_DOOR_OPEN, 1f, 0.8f);
        }, ticks);
    }

    private String roomName(String id) {
        ZMap.Room r = map.rooms.get(id);
        return r == null ? id : r.name;
    }

    // ── Spielerzahl ──────────────────────────────────────────────────

    /** Anpassung an die Spielerzahl (config scaling.&lt;anzahl&gt;.&lt;key&gt;), Standard 1.0. */
    public double scale(String key) {
        int n = Math.max(1, Math.min(4, alivePlayersCount()));
        return plugin.getConfig().getDouble("scaling." + n + "." + key, 1.0);
    }

    /**
     * Boss- & Fähigkeiten-Anpassung an die Spielerzahl (boss-scaling.<n>.<key>):
     * health/damage = Bosse, abilities = Fähigkeiten-Schaden, summons = beschworene Gegner, cooldown = Abklingzeit.
     */
    public double bossScale(String key) {
        int n = Math.max(1, Math.min(4, alivePlayersCount()));
        double def = switch (key) {
            case "health" -> new double[]{0.35, 0.5, 0.75, 1.0}[n - 1];
            case "damage" -> new double[]{0.5, 0.65, 0.85, 1.0}[n - 1];
            case "abilities" -> new double[]{0.5, 0.6, 0.8, 1.0}[n - 1];
            case "summons" -> new double[]{0.34, 0.5, 0.75, 1.0}[n - 1];
            case "cooldown" -> new double[]{1.6, 1.35, 1.15, 1.0}[n - 1];
            default -> 1.0;
        };
        return plugin.getConfig().getDouble("boss-scaling." + n + "." + key, def);
    }

    private int alivePlayersCount() {
        return state == State.RUNNING ? players.size() : Math.max(1, players.size());
    }

    // ── Shops ────────────────────────────────────────────────────────

    public void notEnough(Player p, int missing) {
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
        p.sendActionBar(Msg.mm("<bad>Dir fehlen <g>" + Msg.num(missing) + " Gold"));
    }

    public void useShop(ZPlayer z, Player p, ZMap.Shop s) {
        switch (s.type) {
            case WEAPON -> buyWeapon(z, p, s);
            case ARMOR -> buyArmor(z, p, s);
            case PERK -> buyPerk(z, p, s);
            case POWER -> {
                if (power) {
                    p.sendActionBar(Msg.mm("<mut>Der Strom ist bereits an."));
                    return;
                }
                power = true;
                Block b = world().getBlockAt(s.x, s.y, s.z);
                if (b.getBlockData() instanceof org.bukkit.block.data.Powerable pw) {
                    pw.setPowered(true);
                    b.setBlockData(pw, false);
                }
                broadcast("<acc>⚡ " + Msg.esc(z.name) + " hat den Strom eingeschaltet! <mut>Perks & Maschinen sind jetzt aktiv.");
                for (ZPlayer o : players.values()) {
                    Player op = o.player();
                    if (op != null) op.showTitle(Title.title(Component.empty(), Msg.mm("<acc>⚡ Strom ist an"),
                            Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(2), Duration.ofMillis(400))));
                }
                playSound(Sound.BLOCK_BEACON_ACTIVATE, 1f);
                horde.powerOn();
                announce("power");
            }
            case ULTIMATE -> upgrade(z, p, s);
            case TEAM -> plugin.menus().openTeam(p, this, z);
            case LUCKY -> lucky(z, p, s);
            case UPGRADE -> refine(z, p, s);
            case TRAP -> trap(z, p, s);
        }
    }

    // ── Veredler ─────────────────────────────────────────────────────

    private static final String[] ELEMENTS = {"feuer", "frost", "blitz", "gift"};

    private void refine(ZPlayer z, Player p, ZMap.Shop s) {
        if (plugin.getConfig().getBoolean("game.ultimate-needs-power", true) && !power) {
            p.sendActionBar(Msg.mm("<bad>Kein Strom! <mut>Der Veredler braucht Strom."));
            return;
        }
        WeaponSlot ws = z.slot(p.getInventory().getHeldItemSlot());
        if (ws == null || !ws.weapon.usesAmmo()) {
            p.sendActionBar(Msg.mm("<bad>Halte eine Schusswaffe in der Hand, die du veredeln willst."));
            return;
        }
        if (z.gold < s.price) {
            notEnough(p, s.price - z.gold);
            return;
        }
        z.gold -= s.price;
        z.upgrades++;
        List<String> pool = new ArrayList<>(List.of(ELEMENTS));
        if (ws.element != null) pool.remove(ws.element);
        ws.element = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        renderInventory(z);
        World w = world();
        Location l = s.loc(w).add(0, 1.2, 0);
        w.spawnParticle(Particle.ENCHANT, l, 60, 0.4, 0.6, 0.4, 0.8);
        w.spawnParticle(Particle.TOTEM_OF_UNDYING, l, 15, 0.3, 0.4, 0.3, 0.2);
        p.playSound(p.getLocation(), Sound.BLOCK_SMITHING_TABLE_USE, 1f, 1f);
        p.playSound(p.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 1.2f);
        p.sendActionBar(Msg.mm("<ok>Veredelt: " + de.crafterteam.zombies.game.Combat.elementLore(ws.element)));
    }

    // ── Fallen ───────────────────────────────────────────────────────

    private final Map<String, long[]> traps = new HashMap<>();   // shopId → {aktivBis, abklingBis}
    private final Map<String, UUID> trapOwner = new HashMap<>();

    private void trap(ZPlayer z, Player p, ZMap.Shop s) {
        long now = Bukkit.getCurrentTick();
        long[] t = traps.get(s.id);
        if (t != null && now < t[0]) {
            p.sendActionBar(Msg.mm("<mut>Die Falle ist schon aktiv."));
            return;
        }
        if (t != null && now < t[1]) {
            p.sendActionBar(Msg.mm("<bad>Die Falle lädt noch <dim>(" + (t[1] - now + 19) / 20 + " s)"));
            return;
        }
        if (z.gold < s.price) {
            notEnough(p, s.price - z.gold);
            return;
        }
        z.gold -= s.price;
        z.trapsUsed++;
        int secs = plugin.getConfig().getInt("traps.seconds", 20);
        traps.put(s.id, new long[]{now + 20L * secs, now + 20L * (secs + plugin.getConfig().getInt("traps.cooldown", 60))});
        trapOwner.put(s.id, z.id);
        Block b = world().getBlockAt(s.x, s.y, s.z);
        world().playSound(b.getLocation(), "feuer".equals(s.arg) ? Sound.ITEM_FIRECHARGE_USE : Sound.BLOCK_BEACON_POWER_SELECT, 1.5f, 1f);
        broadcast("<#FF5A28>" + ("feuer".equals(s.arg) ? "🔥" : "⚡") + " " + Msg.esc(z.name) + " hat eine Falle aktiviert!");
    }

    private void tickTraps(long now) {
        if (traps.isEmpty() || !every(10)) return;
        World w = world();
        double radius = plugin.getConfig().getDouble("traps.radius", 5);
        for (var e : traps.entrySet()) {
            if (now >= e.getValue()[0]) continue;
            ZMap.Shop s = map.shops.get(e.getKey());
            if (s == null) continue;
            boolean fire = "feuer".equals(s.arg);
            Location c = s.loc(w).add(0, 0.5, 0);
            for (int i = 0; i < 10; i++) {
                double a = ThreadLocalRandom.current().nextDouble(Math.PI * 2), r = ThreadLocalRandom.current().nextDouble(radius);
                w.spawnParticle(fire ? Particle.FLAME : Particle.ELECTRIC_SPARK, c.clone().add(Math.cos(a) * r, 0.2, Math.sin(a) * r), 2, 0.1, 0.3, 0.1, 0.02);
            }
            Player owner = Bukkit.getPlayer(trapOwner.getOrDefault(e.getKey(), new UUID(0, 0)));
            for (Entity en : w.getNearbyEntities(c, radius, 3, radius)) {
                if (!(en instanceof LivingEntity le) || horde.get(le) == null || le.isDead()) continue;
                Horde.ZMob m = horde.get(le);
                double max = le.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH) == null ? 20 : le.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
                double dmg = m.type.boss ? max * 0.02 : Math.max(4, max * plugin.getConfig().getDouble("traps.damage", 0.3));
                le.setNoDamageTicks(0);
                plugin.combat().gunDamage(true);
                try {
                    if (owner != null && owner.isOnline() && owner.getWorld() == w) le.damage(dmg, owner);
                    else le.damage(dmg);
                } finally {
                    plugin.combat().gunDamage(false);
                }
                if (fire) le.setFireTicks(60);
                else w.spawnParticle(Particle.ELECTRIC_SPARK, le.getLocation().add(0, 1, 0), 8, 0.2, 0.5, 0.2, 0.1);
            }
            if (!fire && every(20)) w.playSound(c, Sound.BLOCK_BEACON_AMBIENT, 1.2f, 1.8f);
        }
    }

    private void buyWeapon(ZPlayer z, Player p, ZMap.Shop s) {
        Weapon w = Weapon.get(s.arg);
        if (w == null) return;
        if (weekly(Weekly.PISTOLEN) && !w.id().equals("pistole")) {
            p.sendActionBar(Msg.mm("<bad>Wochen-Challenge „Nur Pistole“: <mut>keine anderen Waffen."));
            return;
        }
        int owned = z.find(w);
        if (owned > 0) {
            WeaponSlot ws = z.slots[owned];
            int price = Math.max(1, s.price / 2);
            if (ws.ammo >= w.ammo(ws.level) - ws.clip) {
                p.sendActionBar(Msg.mm("<mut>Deine Munition ist voll."));
                return;
            }
            if (z.gold < price) {
                notEnough(p, price - z.gold);
                return;
            }
            z.gold -= price;
            ws.refill();
            renderInventory(z);
            bought(p, "Munition für " + w.name());
            return;
        }
        if (z.gold < s.price) {
            notEnough(p, s.price - z.gold);
            return;
        }
        if (!giveWeapon(z, p, w, 0)) return;
        z.gold -= s.price;
        bought(p, w.name());
    }

    /** Waffe geben: freier Platz, sonst die gehaltene Waffe ersetzen. */
    public boolean giveWeapon(ZPlayer z, Player p, Weapon w, int level) {
        int slot = z.freeSlot();
        if (slot < 0) {
            int held = p.getInventory().getHeldItemSlot();
            if (held >= 1 && held <= z.maxSlots()) slot = held;
        }
        if (slot < 0) {
            p.sendActionBar(Msg.mm("<bad>Halte die Waffe in der Hand, die du ersetzen willst."));
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
            return false;
        }
        z.slots[slot] = new WeaponSlot(w, level);
        p.getInventory().setHeldItemSlot(slot);
        renderInventory(z);
        return true;
    }

    private void bought(Player p, String what) {
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.2f);
        p.sendActionBar(Msg.mm("<ok>Gekauft: <txt>" + Msg.esc(what)));
    }

    public static String armorName(String arg) {
        String[] p = arg.toLowerCase().split("_");
        String mat = switch (p[0]) {
            case "leather", "leder" -> "Leder";
            case "gold" -> "Gold";
            case "iron", "eisen" -> "Eisen";
            case "diamond", "diamant" -> "Diamant";
            default -> p[0];
        };
        boolean upper = armorUpper(arg);
        return mat + (upper ? "-Helm & Brustpanzer" : "-Hose & Stiefel");
    }

    /** Rüstungs-Shop-Argument: "&lt;leather|gold|iron|diamond&gt;_&lt;upper|lower&gt;" (auch leder/eisen/diamant, oben/unten). */
    public static boolean armorUpper(String arg) {
        String a = arg.toLowerCase();
        return !(a.endsWith("_lower") || a.endsWith("_unten"));
    }

    private static int armorTier(String arg) {
        String m = arg.toLowerCase().split("_")[0];
        return switch (m) {
            case "leather", "leder" -> 1;
            case "gold" -> 2;
            case "iron", "eisen" -> 3;
            case "diamond", "diamant" -> 4;
            default -> 1;
        };
    }

    /** Für Itemrahmen: Brustpanzer bzw. Hose der Stufe. */
    private static Material armorPiece(String arg) {
        return armorMaterial(arg);
    }

    private static Material armorMaterial(String arg) {
        boolean upper = armorUpper(arg);
        return switch (armorTier(arg)) {
            case 2 -> upper ? Material.GOLDEN_CHESTPLATE : Material.GOLDEN_LEGGINGS;
            case 3 -> upper ? Material.IRON_CHESTPLATE : Material.IRON_LEGGINGS;
            case 4 -> upper ? Material.DIAMOND_CHESTPLATE : Material.DIAMOND_LEGGINGS;
            default -> upper ? Material.LEATHER_CHESTPLATE : Material.LEATHER_LEGGINGS;
        };
    }

    private void buyArmor(ZPlayer z, Player p, ZMap.Shop s) {
        boolean upper = armorUpper(s.arg);
        int tier = armorTier(s.arg);
        int current = upper ? z.armorUpper : z.armorLower;
        if (current >= tier) {
            p.sendActionBar(Msg.mm("<mut>Du hast bereits gleichwertige oder bessere Rüstung."));
            return;
        }
        if (z.gold < s.price) {
            notEnough(p, s.price - z.gold);
            return;
        }
        z.gold -= s.price;
        if (upper) z.armorUpper = tier;
        else z.armorLower = tier;
        renderInventory(z);
        bought(p, armorName(s.arg));
    }

    private void buyPerk(ZPlayer z, Player p, ZMap.Shop s) {
        Perk perk = Perk.of(s.arg);
        if (perk == null) return;
        if (plugin.getConfig().getBoolean("game.perks-need-power", true) && !power) {
            p.sendActionBar(Msg.mm("<bad>Kein Strom! <mut>Schalte zuerst den Stromschalter ein."));
            return;
        }
        if (z.perks.contains(perk)) {
            p.sendActionBar(Msg.mm("<mut>Du hast diesen Perk bereits."));
            return;
        }
        int max = plugin.getConfig().getInt("game.max-perks", 3);
        if (max > 0 && z.perks.size() >= max) {
            p.sendActionBar(Msg.mm("<bad>Du kannst höchstens " + max + " Perks haben."));
            return;
        }
        if (z.gold < s.price) {
            notEnough(p, s.price - z.gold);
            return;
        }
        z.gold -= s.price;
        z.perks.add(perk);
        if (perk == Perk.ZAEHEIT) {
            AttributeInstance mh = p.getAttribute(Attribute.MAX_HEALTH);
            if (mh != null) mh.setBaseValue(30);
        }
        renderInventory(z);
        p.playSound(p.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1f, 1f);
        p.sendActionBar(Msg.mm("<ok>Perk: <color:" + perk.color + ">" + perk.display));
    }

    private void upgrade(ZPlayer z, Player p, ZMap.Shop s) {
        if (plugin.getConfig().getBoolean("game.ultimate-needs-power", true) && !power) {
            p.sendActionBar(Msg.mm("<bad>Kein Strom! <mut>Die Ultimate-Maschine braucht Strom."));
            return;
        }
        WeaponSlot ws = z.slot(p.getInventory().getHeldItemSlot());
        if (ws == null) {
            p.sendActionBar(Msg.mm("<bad>Halte die Waffe in der Hand, die du verbessern willst."));
            return;
        }
        if (!ws.canUpgrade()) {
            p.sendActionBar(Msg.mm("<mut>Diese Waffe ist bereits auf der höchsten Stufe."));
            return;
        }
        if (z.gold < s.price) {
            notEnough(p, s.price - z.gold);
            return;
        }
        z.gold -= s.price;
        ws.level++;
        ws.refill();
        renderInventory(z);
        p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 0.8f, 1.2f);
        p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, p.getLocation().add(0, 1, 0), 20, 0.4, 0.6, 0.4);
        p.sendActionBar(Msg.mm("<ok>Verbessert: <txt>" + ws.weapon.displayName(ws.level)));
    }

    private void lucky(ZPlayer z, Player p, ZMap.Shop s) {
        long now = Bukkit.getCurrentTick();
        if (weekly(Weekly.PISTOLEN)) {
            p.sendActionBar(Msg.mm("<bad>Wochen-Challenge „Nur Pistole“: <mut>die Glückskiste ist zu."));
            return;
        }
        LuckyRoll r = lucky.get(s.id);
        if (r == null && luckyActive != null && !luckyActive.equals(s.id)) {
            ZMap.Shop act = map.shops.get(luckyActive);
            p.playSound(p.getLocation(), Sound.BLOCK_CHEST_LOCKED, 0.8f, 1f);
            p.sendActionBar(Msg.mm("<mut>Leer. Die <light_purple>Glückskiste</light_purple> steht gerade: <txt>" + luckyWhere(act)));
            return;
        }
        if (r != null && now < r.takeEnd) {
            if (now < r.rollEnd) return;
            if (!r.owner.equals(z.id)) {
                p.sendActionBar(Msg.mm("<bad>Diese Waffe gehört einem Mitspieler."));
                return;
            }
            if (giveWeapon(z, p, r.result, 0)) {
                bought(p, r.result.name());
                if (r.display != null) r.display.remove();
                lucky.remove(s.id);
                afterLucky();
            }
            return;
        }
        if (z.gold < s.price) {
            notEnough(p, s.price - z.gold);
            return;
        }
        z.gold -= s.price;
        z.luckyOpened++;
        List<Weapon> pool = new ArrayList<>();
        for (String id : plugin.getConfig().getStringList("game.lucky-pool")) {
            Weapon w = Weapon.get(id);
            if (w != null) pool.add(w);
        }
        if (pool.isEmpty()) for (Weapon w : Weapon.all())
            if (!w.id().equals("messer") && !w.id().equals("pistole") && !w.id().equals("strahlenkanone")) pool.add(w);
        pool.removeIf(w -> w.id().equals("strahlenkanone"));
        LuckyRoll roll = new LuckyRoll();
        roll.owner = z.id;
        roll.result = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        // Wunderwaffe: sehr selten (und nur, wenn man sie noch nicht hat)
        Weapon wonder = Weapon.get("strahlenkanone");
        boolean hasWonder = false;
        for (WeaponSlot w : z.slots) if (w != null && w.weapon == wonder) hasWonder = true;
        if (wonder != null && !hasWonder && round >= plugin.getConfig().getInt("wonder-weapon.from-round", 5)
                && ThreadLocalRandom.current().nextDouble() < plugin.getConfig().getDouble("wonder-weapon.chance", 0.04)) {
            roll.result = wonder;
            broadcast("<gradient:#7CFF9B:#B45CFF><b>✦ " + Msg.esc(p.getName()) + " hat die WUNDERWAFFE gezogen!</b></gradient>");
            playSound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f);
        }
        roll.rollEnd = now + 60;
        roll.takeEnd = roll.rollEnd + 200;
        roll.display = world().spawn(s.loc(world()).add(0, 1.3, 0), ItemDisplay.class, e -> {
            e.setBillboard(Display.Billboard.VERTICAL);
            e.setPersistent(false);
            e.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.6f), new AxisAngle4f()));
            tagEntity(e);
        });
        lucky.put(s.id, roll);
        luckyUses++;
        p.playSound(p.getLocation(), Sound.BLOCK_CHEST_OPEN, 1f, 1f);
    }

    private Location luckyCenter(ZMap.Shop s) {
        Location l = s.loc(world());
        if (s.pair != null) l = l.add((s.pair.getBlockX() - s.x) * 0.5, 0, (s.pair.getBlockZ() - s.z) * 0.5);
        return l;
    }

    private String luckyWhere(ZMap.Shop s) {
        if (s == null) return "?";
        ZMap.Room r = s.room == null ? null : map.rooms.get(s.room);
        String name = r != null ? r.name : "irgendwo anders";
        return Msg.esc(name) + (s.room != null && !openRooms.contains(s.room) ? " <dim>(noch verschlossen)" : "");
    }

    private List<ZMap.Shop> luckyShops() {
        List<ZMap.Shop> l = new ArrayList<>();
        for (ZMap.Shop s : map.shops.values()) if (s.type == ZMap.ShopType.LUCKY) l.add(s);
        return l;
    }

    /** Nach einer genommenen/verfallenen Waffe: evtl. umziehen. */
    private void afterLucky() {
        if (luckyUses >= luckyMoveAt && luckyShops().size() > 1 && lucky.isEmpty()) moveLucky(true);
    }

    /** Neue aktive Glückskiste wählen (announce = Umzug während der Partie). */
    private void moveLucky(boolean announce) {
        List<ZMap.Shop> all = luckyShops();
        if (all.isEmpty()) return;
        World w = world();
        ZMap.Shop old = luckyActive == null ? null : map.shops.get(luckyActive);
        List<ZMap.Shop> pool = new ArrayList<>(all);
        if (old != null && pool.size() > 1) pool.remove(old);
        if (!announce) {
            // Zu Beginn eine Kiste in einem offenen Raum bevorzugen (Hypixel-Stil: nie ganz unerreichbar)
            List<ZMap.Shop> open = new ArrayList<>();
            for (ZMap.Shop s : pool) if (s.room == null || s.room.equals(map.startRoom)) open.add(s);
            if (!open.isEmpty() && ThreadLocalRandom.current().nextInt(3) > 0) pool = open;
        }
        ZMap.Shop next = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        luckyActive = next.id;
        luckyUses = 0;
        int min = plugin.getConfig().getInt("game.lucky-moves.min", 3), max = plugin.getConfig().getInt("game.lucky-moves.max", 6);
        luckyMoveAt = min + ThreadLocalRandom.current().nextInt(Math.max(1, max - min + 1));
        if (w == null) return;
        for (ZMap.Shop s : all) {
            boolean act = s.id.equals(luckyActive) || all.size() == 1;
            TextDisplay t = luckyHolo.get(s.id);
            if (t != null && t.isValid()) t.setVisibleByDefault(act);
            lid(w, s.x, s.y, s.z, act);
            if (s.pair != null) lid(w, s.pair.getBlockX(), s.pair.getBlockY(), s.pair.getBlockZ(), act);
        }
        if (announce && old != null) {
            Location o = luckyCenter(old).add(0, 0.8, 0);
            w.spawnParticle(Particle.CLOUD, o, 25, 0.5, 0.4, 0.5, 0.02);
            w.playSound(o, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.8f);
            Location n = luckyCenter(next).add(0, 0.8, 0);
            w.spawnParticle(Particle.WITCH, n, 30, 0.5, 0.5, 0.5, 0.05);
            w.playSound(n, Sound.BLOCK_ENDER_CHEST_OPEN, 1f, 1f);
            broadcast("<light_purple>✦ Die Glückskiste ist umgezogen! <mut>Jetzt: <txt>" + luckyWhere(next));
            announce("lucky");
        }
    }

    private static void lid(World w, int x, int y, int z, boolean open) {
        Block b = w.getBlockAt(x, y, z);
        if (b.getState() instanceof org.bukkit.block.Lidded l) {
            if (open) l.open();
            else l.close();
        }
    }

    /** Aktive Glückskiste für die Karte. */
    public ZMap.Shop activeLucky() {
        return luckyActive == null ? null : map.shops.get(luckyActive);
    }

    private void tickLucky(long now) {
        Iterator<Map.Entry<String, LuckyRoll>> it = lucky.entrySet().iterator();
        while (it.hasNext()) {
            LuckyRoll r = it.next().getValue();
            if (r.display == null || !r.display.isValid()) {
                it.remove();
                continue;
            }
            if (now < r.rollEnd) {
                List<Weapon> all = new ArrayList<>(Weapon.all());
                Weapon w = all.get(ThreadLocalRandom.current().nextInt(all.size()));
                r.display.setItemStack(Items.model(new ItemStack(w.material()), w.model(0)));
                r.display.getWorld().playSound(r.display.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.3f, 1.5f + (float) Math.random() * 0.5f);
            } else if (now < r.rollEnd + 5) {
                r.display.setItemStack(Items.model(new ItemStack(r.result.material()), r.result.model(0)));
                Player owner = Bukkit.getPlayer(r.owner);
                if (owner != null) owner.sendActionBar(Msg.mm("<light_purple>Glückskiste: <txt>" + r.result.name() + " <mut>– Rechtsklick zum Nehmen!"));
            } else if (now >= r.takeEnd) {
                r.display.remove();
                it.remove();
                if (lucky.isEmpty()) Bukkit.getScheduler().runTask(plugin, this::afterLucky);
            }
        }
        if (every(20) && luckyActive != null && luckyShops().size() > 1) {
            ZMap.Shop s = map.shops.get(luckyActive);
            if (s != null) world().spawnParticle(Particle.END_ROD, luckyCenter(s).add(0, 1.0, 0), 2, 0.35, 0.25, 0.35, 0.01);
        }
    }

    // ── Team-Maschine ────────────────────────────────────────────────

    public int dragonPrice() {
        return dragonPrice;
    }

    public void ammoSupply() {
        for (ZPlayer z : players.values()) {
            for (WeaponSlot ws : z.slots) if (ws != null && ws.weapon.usesAmmo()) ws.refill();
            renderInventory(z);
        }
    }

    public void dragonsWrath(Location center) {
        dragonPrice += plugin.getConfig().getInt("prices.dragon-increase", 1000);
        World w = world();
        w.playSound(center, Sound.ENTITY_ENDER_DRAGON_GROWL, 2f, 1f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (state != State.RUNNING) return;
            w.spawnParticle(Particle.DRAGON_BREATH, center, 300, 7, 2, 7, 0.02);
            w.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.6f);
            horde.dragonBlast(center, 15);
        }, 40L);
    }

    // ── Power-Ups ────────────────────────────────────────────────────

    public void maybeDrop(Location l) {
        if (dropsThisRound >= plugin.getConfig().getInt("powerups.max-per-round", 2)) return;
        if (ThreadLocalRandom.current().nextDouble() >= plugin.getConfig().getDouble("powerups.chance", 0.03)) return;
        List<PowerUp> pool = new ArrayList<>(List.of(PowerUp.INSTAKILL, PowerUp.MAXAMMO, PowerUp.DOUBLEGOLD, PowerUp.CARPENTER));
        if (!bonusGoldUsed && round <= 15) pool.add(PowerUp.BONUSGOLD);
        if (round >= 4 && ThreadLocalRandom.current().nextInt(3) == 0) pool.add(PowerUp.TOTEM);
        PowerUp type = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        if (type == PowerUp.BONUSGOLD) bonusGoldUsed = true;
        dropsThisRound++;
        Location at = l.clone().add(0, 0.9, 0);
        ItemDisplay item = at.getWorld().spawn(at, ItemDisplay.class, e -> {
            e.setItemStack(type.icon.isEmpty() ? new ItemStack(Material.TOTEM_OF_UNDYING) : Items.model(new ItemStack(Material.GOLD_NUGGET), type.icon));
            e.setBillboard(Display.Billboard.VERTICAL);
            e.setGlowing(true);
            e.setPersistent(false);
            e.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.8f), new AxisAngle4f()));
            tagEntity(e);
        });
        TextDisplay label = text(at.clone().add(0, 0.7, 0), type.color + "<b>" + type.display);
        drops.add(new Drop(type, item, label, Bukkit.getCurrentTick() + 20L * plugin.getConfig().getInt("powerups.lifetime", 20)));
        at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
    }

    private void tickDrops(long now) {
        Iterator<Drop> it = drops.iterator();
        while (it.hasNext()) {
            Drop d = it.next();
            if (!d.item.isValid() || now >= d.expires) {
                d.item.remove();
                d.label.remove();
                it.remove();
                continue;
            }
            if (d.expires - now < 100) d.item.setGlowing((now / 5) % 2 == 0);
            Location l = d.item.getLocation();
            for (ZPlayer z : alivePlayers()) {
                Player p = z.player();
                if (p.getWorld() == l.getWorld() && p.getLocation().add(0, 0.9, 0).distanceSquared(l) < 2.6) {
                    activate(d.type, z);
                    d.item.remove();
                    d.label.remove();
                    it.remove();
                    break;
                }
            }
        }
    }

    private void activate(PowerUp type, ZPlayer by) {
        long now = Bukkit.getCurrentTick();
        switch (type) {
            case INSTAKILL -> instaKillUntil = now + 20L * plugin.getConfig().getInt("powerups.instakill-seconds", 10);
            case DOUBLEGOLD -> doubleGoldUntil = now + 20L * plugin.getConfig().getInt("powerups.doublegold-seconds", 30);
            case MAXAMMO -> ammoSupply();
            case CARPENTER -> {
                repairAllWindows();
                for (ZPlayer z : players.values()) z.addGold(200);
            }
            case BONUSGOLD -> {
                for (ZPlayer z : players.values()) z.addGold(500);
            }
            case TOTEM -> {
                by.totem = true;
                Player bp = by.player();
                if (bp != null) Msg.send(bp, "<ok>👼 Schutzengel: <mut>Wenn du das nächste Mal fällst, stehst du von selbst wieder auf.");
            }
        }
        for (ZPlayer z : players.values()) {
            Player p = z.player();
            if (p == null) continue;
            p.showTitle(Title.title(Component.empty(), Msg.mm(type.color + "<b>" + type.display + "</b> <mut>(" + Msg.esc(by.name) + ")"),
                    Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(1500), Duration.ofMillis(400))));
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.6f);
        }
    }

    private void clearDrops() {
        for (Drop d : drops) {
            d.item.remove();
            d.label.remove();
        }
        drops.clear();
    }

    // ── Inventar & Anzeige ───────────────────────────────────────────

    public void renderInventory(ZPlayer z) {
        Player p = z.player();
        if (p == null) return;
        PlayerInventory inv = p.getInventory();
        inv.clear();
        for (int i = 0; i < z.slots.length; i++) {
            WeaponSlot ws = z.slots[i];
            if (ws != null) {
                ItemStack it = plugin.combat().weaponItem(ws, i, p);
                if (i == 0) {
                    String g = "<mut>Granaten (Q): <txt>💣 " + z.frag + " <dim>· <txt>🔥 " + z.molotov + " <dim>· <txt>🎯 " + z.decoy
                            + " <dim>(Shift+Q = Molotow/Köder)";
                    it.editMeta(m -> {
                        List<Component> lore = m.lore() == null ? new ArrayList<>() : new ArrayList<>(m.lore());
                        lore.add(Msg.mm(g).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
                        m.lore(lore);
                    });
                }
                inv.setItem(i, it);
            } else if (i == 3 && z.maxSlots() < 3) inv.setItem(i, Items.tag(Items.of(Material.GRAY_DYE, "<dim>Gesperrt", "<mut>Kaufe den Perk <txt>Extrawaffe"), "locked"));
            else if (i <= z.maxSlots()) inv.setItem(i, Items.tag(Items.of(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<mut>Freier Waffenplatz"), "empty"));
        }
        int s = 5;
        for (Perk perk : z.perks) {
            inv.setItem(s++, Items.tag(Items.icon(perk.icon(), Material.POTION, "<color:" + perk.color + "><b>" + perk.display, "<mut>" + perk.description), "perk"));
            if (s > 7) break;
        }
        inv.setItem(8, Items.tag(Items.icon("gold", Material.GOLD_NUGGET, "<g><b>" + Msg.num(z.gold) + " Gold"), "gold"));
        z.shownGold = z.gold;
        if (orientation != null) inv.setItem(4, orientation.item());
        inv.setHelmet(armor(z.armorUpper, true, true));
        inv.setChestplate(armor(z.armorUpper, true, false));
        inv.setLeggings(armor(z.armorLower, false, true));
        inv.setBoots(armor(z.armorLower, false, false));
    }

    private static ItemStack armor(int tier, boolean upper, boolean first) {
        if (tier <= 0) return null;
        String m = switch (tier) {
            case 1 -> "LEATHER";
            case 2 -> "GOLDEN";
            case 3 -> "IRON";
            default -> "DIAMOND";
        };
        String piece = upper ? (first ? "HELMET" : "CHESTPLATE") : (first ? "LEGGINGS" : "BOOTS");
        Material mat = Material.matchMaterial(m + "_" + piece);
        return mat == null ? null : Items.of(mat, "<info>Rüstung");
    }

    private void updateDisplay() {
        // Bossbar
        long now = Bukkit.getCurrentTick();
        if (state == State.RUNNING && round > 0) {
            LivingEntity boss = horde.boss();
            if (boss != null) {
                MobType t = horde.type(boss);
                double max = boss.getAttribute(Attribute.MAX_HEALTH) == null ? 1 : boss.getAttribute(Attribute.MAX_HEALTH).getValue();
                bar.name(Msg.mm("<blood><b>" + (t == null ? "Boss" : t.name) + "</b> <txt>" + (int) Math.ceil(horde.shownHealth(boss)) + "❤"));
                bar.progress((float) Math.max(0, Math.min(1, boss.getHealth() / max)));
                bar.color(BossBar.Color.RED);
            } else {
                int left = horde.remaining();
                String extra = (instaKill() ? " <blood>☠ Sofort-Tod " + (instaKillUntil - now) / 20 + "s" : "")
                        + (now < doubleGoldUntil ? " <g>✦ 2× Gold " + (doubleGoldUntil - now) / 20 + "s" : "");
                bar.name(Msg.mm(nextRoundAt > 0 ? "<ok>Nächste Runde in " + Math.max(0, (nextRoundAt - now) / 20) + "s" + extra
                        : "<blood><b>Runde " + round + "</b> <dim>· <txt>" + left + " <mut>Gegner übrig" + extra));
                bar.progress(nextRoundAt > 0 || horde.total() == 0 ? 1f : (float) Math.max(0, Math.min(1, left / (double) horde.total())));
                bar.color(BossBar.Color.GREEN);
            }
        } else {
            bar.name(Msg.mm("<pri>" + Msg.esc(map.display) + " <dim>· <mut>" + theme.name));
            bar.progress(1f);
        }
        // Seitenleiste
        List<String> lines = new ArrayList<>();
        lines.add("<dim>" + java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yy")) + " <dim>#" + id);
        lines.add("");
        lines.add("<mut>Map: <txt>" + Msg.esc(map.display));
        if (state == State.RUNNING || state == State.ENDING) {
            lines.add("<mut>Runde: <blood>" + round + (endless() ? "" : "<dim>/" + maxRounds()));
            lines.add("<mut>Gegner: <txt>" + horde.remaining());
            lines.add("<mut>Strom: " + (power ? "<acc>⚡ an" : "<dim>aus"));
            lines.add("");
            for (ZPlayer z : players.values()) {
                Player zp = z.player();
                String nm = zp != null ? plugin.ranks().coloredName(zp) : Msg.esc(z.name);
                String mark = switch (z.state) {
                    case ALIVE -> "<ok>●";
                    case DOWNED -> "<acc>✚";
                    case DEAD -> "<blood>☠";
                };
                lines.add(mark + " " + nm + " <g>" + Msg.num(z.gold));
            }
            lines.add("");
            long secs = startedAt == 0 ? 0 : (System.currentTimeMillis() - startedAt) / 1000;
            lines.add("<mut>Zeit: <txt>" + String.format("%d:%02d", secs / 60, secs % 60));
        } else {
            lines.add("<mut>Thema: <txt>" + theme.name);
            lines.add("<mut>Spieler: <txt>" + players.size() + "/" + map.maxPlayers + " <dim>(ab " + minPlayers() + ")");
            lines.add("<mut>Schwierigkeit: " + difficulty.color + difficulty.display);
            lines.add("");
            lines.add(state == State.COUNTDOWN ? "<mut>Start in <pri>" + countdown + "s"
                    : "<mut>Noch <txt>" + Math.max(0, minPlayers() - players.size()) + " <mut>Spieler fehlen");
        }
        lines.add("");
        lines.add(plugin.getConfig().getString("scoreboard.footer", "<pri>crafterteam.de"));
        int n = Math.min(15, lines.size());
        for (int i = 0; i < 15; i++) {
            String entry = "l" + i;
            String line = i < n ? lines.get(i) + "#" + (n - i) : null;
            if (java.util.Objects.equals(line, lastLines[i])) continue;   // nur Geändertes senden
            lastLines[i] = line;
            if (i < n) {
                var score = sidebar.getScore(entry);
                score.setScore(n - i);
                score.customName(Msg.mm(lines.get(i).isEmpty() ? "<dim> " : lines.get(i)));
            } else board.resetScores(entry);
        }
        // Gold-Item nur bei Änderung neu setzen
        if (state == State.RUNNING) for (ZPlayer z : players.values()) {
            Player p = z.player();
            if (p != null && z.state != ZPlayer.State.DEAD && z.shownGold != z.gold) {
                z.shownGold = z.gold;
                p.getInventory().setItem(8, Items.tag(Items.icon("gold", Material.GOLD_NUGGET, "<g><b>" + Msg.num(z.gold) + " Gold"), "gold"));
            }
        }
    }

    // ── Nachrichten ──────────────────────────────────────────────────

    // ── Highlights ───────────────────────────────────────────────────
    private String closestSave, bossKiller;
    private long closestSaveTicks;

    void bossKilled(String name, String boss) {
        bossKiller = name + " erledigt " + boss;
    }

    private List<String> highlights() {
        List<String> h = new ArrayList<>();
        ZPlayer combo = null, head = null;
        for (ZPlayer z : players.values()) {
            if (combo == null || z.bestCombo > combo.bestCombo) combo = z;
            if (head == null || z.headshotKills > head.headshotKills) head = z;
        }
        if (combo != null && combo.bestCombo >= 5) h.add("🔥 Längste Kill-Serie: <txt>" + Msg.esc(combo.name) + " <mut>(" + combo.bestCombo + "er)");
        if (head != null && head.headshotKills >= 5) h.add("✦ Kopfschuss-König: <txt>" + Msg.esc(head.name) + " <mut>(" + head.headshotKills + ")");
        if (closestSave != null) h.add("✚ Knappste Rettung: <txt>" + Msg.esc(closestSave));
        if (bossKiller != null) h.add("☠ Boss-Kill: <txt>" + Msg.esc(bossKiller));
        if (secretsFound >= SECRETS) h.add("🔮 Geheimnis gelüftet!");
        return h;
    }

    // ── Granaten ─────────────────────────────────────────────────────
    public enum Grenade {
        SPLITTER("Splittergranate", "💣", Material.FIREWORK_STAR), MOLOTOW("Molotow", "🔥", Material.FIRE_CHARGE), KOEDER("Köder", "🎯", Material.ENDER_EYE);
        public final String display, icon;
        public final Material item;

        Grenade(String d, String i, Material m) {
            display = d;
            icon = i;
            item = m;
        }
    }

    /** Q: Granate werfen (Splitter → Molotow → Köder, je nachdem was man hat). */
    public void throwGrenade(ZPlayer z, Player p) {
        if (state != State.RUNNING || !z.alive()) return;
        Grenade g = z.frag > 0 ? Grenade.SPLITTER : z.molotov > 0 ? Grenade.MOLOTOW : z.decoy > 0 ? Grenade.KOEDER : null;
        if (p.isSneaking()) g = z.molotov > 0 ? Grenade.MOLOTOW : z.decoy > 0 ? Grenade.KOEDER : g;
        if (g == null) {
            p.sendActionBar(Msg.mm("<mut>Keine Granaten. <dim>Kaufen an der Team-Maschine"));
            return;
        }
        long now = Bukkit.getCurrentTick();
        if (now - z.lastThrow < 20) return;
        z.lastThrow = now;
        switch (g) {
            case SPLITTER -> z.frag--;
            case MOLOTOW -> z.molotov--;
            case KOEDER -> z.decoy--;
        }
        final Grenade type = g;
        org.bukkit.entity.Snowball sb = p.launchProjectile(org.bukkit.entity.Snowball.class, p.getLocation().getDirection().multiply(1.25));
        sb.setItem(new ItemStack(type.item));
        sb.getPersistentDataContainer().set(new org.bukkit.NamespacedKey(plugin, "grenade"), org.bukkit.persistence.PersistentDataType.STRING, type.name());
        tagEntity(sb);
        p.playSound(p.getLocation(), Sound.ENTITY_SNOWBALL_THROW, 1f, 0.6f);
        renderInventory(z);
    }

    /** Granate gelandet (vom Listener). */
    public void grenadeHit(Player thrower, String typeName, Location at) {
        Grenade g;
        try {
            g = Grenade.valueOf(typeName);
        } catch (IllegalArgumentException ex) {
            return;
        }
        World w = at.getWorld();
        switch (g) {
            case SPLITTER -> explodeAt(thrower, at, 4.5, 35 + round * 4.0, true);
            case MOLOTOW -> {
                w.playSound(at, Sound.BLOCK_GLASS_BREAK, 1f, 0.8f);
                fires.add(new FireZone(at.clone(), Bukkit.getCurrentTick() + 120, thrower == null ? null : thrower.getUniqueId()));
            }
            case KOEDER -> {
                horde.decoy(at.clone(), Bukkit.getCurrentTick() + 120);
                TextDisplay t = text(at.clone().add(0, 1.2, 0), "<acc><b>🎯 KÖDER");
                w.playSound(at, Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1.6f);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    t.remove();
                    if (state == State.RUNNING) explodeAt(thrower, at, 4, 25 + round * 3.0, true);
                }, 120L);
            }
        }
    }

    private void explodeAt(Player by, Location at, double r, double dmg, boolean fx) {
        World w = at.getWorld();
        if (fx) {
            w.spawnParticle(Particle.EXPLOSION, at, 3, 0.5, 0.3, 0.5);
            w.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1f);
        }
        for (Entity en : w.getNearbyEntities(at, r, r, r)) {
            if (!(en instanceof LivingEntity le) || horde.get(le) == null || le.isDead()) continue;
            double d = le.getLocation().distance(at);
            double amount = dmg * Math.max(0.25, 1 - d / r) * (horde.get(le).type.boss ? 0.25 : 1);
            hurtMob(by, le, amount);
        }
    }

    private void hurtMob(Player by, LivingEntity le, double amount) {
        le.setNoDamageTicks(0);
        plugin.combat().gunDamage(true);
        try {
            amount /= horde.tough(le);
            if (by != null && by.isOnline() && by.getWorld() == le.getWorld()) le.damage(amount, by);
            else le.damage(amount);
        } finally {
            plugin.combat().gunDamage(false);
        }
        Horde.ZMob hm = horde.get(le);
        if (hm != null && !le.isDead()) horde.updateName(hm);
    }

    private record FireZone(Location at, long until, UUID owner) {
    }

    private final List<FireZone> fires = new ArrayList<>();

    private void tickFires(long now) {
        if (fires.isEmpty() || !every(10)) return;
        fires.removeIf(f -> now >= f.until);
        for (FireZone f : List.copyOf(fires)) {   // Kopie: ein Treffer kann die Partie beenden und die Liste leeren
            if (state != State.RUNNING) return;
            World w = f.at.getWorld();
            w.spawnParticle(Particle.FLAME, f.at, 25, 1.6, 0.2, 1.6, 0.01);
            w.spawnParticle(Particle.LARGE_SMOKE, f.at, 4, 1.4, 0.3, 1.4, 0.01);
            Player owner = f.owner == null ? null : Bukkit.getPlayer(f.owner);
            for (Entity en : w.getNearbyEntities(f.at, 3.2, 2, 3.2)) {
                if (!(en instanceof LivingEntity le) || horde.get(le) == null || le.isDead()) continue;
                le.setFireTicks(60);
                hurtMob(owner, le, (6 + round) * (horde.get(le).type.boss ? 0.3 : 1));
            }
        }
    }

    // ── Geheimnis (versteckte Artefakte) ─────────────────────────────
    private static final int SECRETS = 3;
    private final List<org.bukkit.entity.ItemDisplay> secrets = new ArrayList<>();
    private int secretsFound;

    private void spawnSecrets() {
        clearSecrets();
        secretsFound = 0;
        if (!plugin.getConfig().getBoolean("secrets.enabled", true) || solo && !plugin.getConfig().getBoolean("secrets.solo", true)) return;
        World w = world();
        List<Location> spots = new ArrayList<>();
        for (ZMap.Window win : map.windows.values()) {
            if (win.inside == null || win.room == null || win.room.equals(map.startRoom)) continue;
            spots.add(Loc.parse(w, win.inside));
        }
        // Fenster-Innenpunkte sind immer erreichbar; Shops nur als Ersatz (dahinter könnte „außen“ sein)
        if (spots.size() < SECRETS) for (ZMap.Shop sh : map.shops.values()) {
            if (sh.room == null || sh.room.equals(map.startRoom)) continue;
            Location f = floorNear(sh.loc(w));
            if (f != null) spots.add(f);
        }
        java.util.Collections.shuffle(spots);
        List<Location> chosen = new ArrayList<>();
        for (Location l : spots) {
            if (chosen.size() >= SECRETS) break;
            if (chosen.stream().allMatch(c -> c.distanceSquared(l) > 36)) chosen.add(l);
        }
        for (Location l : spots) if (chosen.size() < SECRETS && !chosen.contains(l)) chosen.add(l);
        for (Location c : chosen) {
            Location l = c.clone().add(0, 0.15, 0);
            final Location at = l;
            secrets.add(w.spawn(at, org.bukkit.entity.ItemDisplay.class, d -> {
                d.setItemStack(new ItemStack(Material.AMETHYST_CLUSTER));
                d.setTransformation(new Transformation(new Vector3f(0, 0.15f, 0), new AxisAngle4f(), new Vector3f(0.35f), new AxisAngle4f()));
                d.setViewRange(0.25f);
                d.setPersistent(false);
                tagEntity(d);
            }));
        }
    }

    /** Freier, begehbarer Platz direkt neben einem Punkt – sonst wäre ein Artefakt in der Wand unerreichbar. */
    private static Location floorNear(Location c) {
        List<int[]> dirs = new ArrayList<>(List.of(new int[]{1, 0}, new int[]{-1, 0}, new int[]{0, 1}, new int[]{0, -1}));
        java.util.Collections.shuffle(dirs);
        for (int[] d : dirs)
            for (int dy = 0; dy >= -2; dy--) {
                Block b = c.getWorld().getBlockAt(c.getBlockX() + d[0], c.getBlockY() + dy, c.getBlockZ() + d[1]);
                if (b.isPassable() && !b.isLiquid() && b.getRelative(0, 1, 0).isPassable() && b.getRelative(0, -1, 0).isSolid())
                    return b.getLocation().add(0.5, 0, 0.5);
            }
        return null;
    }

    private void tickSecrets(long now) {
        if (secrets.isEmpty()) return;
        for (var it = secrets.iterator(); it.hasNext(); ) {
            var d = it.next();
            if (!d.isValid()) {
                it.remove();
                continue;
            }
            if (every(60)) d.getWorld().spawnParticle(Particle.WITCH, d.getLocation().add(0, 0.3, 0), 1, 0.1, 0.1, 0.1, 0);
            for (ZPlayer z : alivePlayers()) {
                Player p = z.player();
                if (p == null || p.getWorld() != d.getWorld() || p.getLocation().distanceSquared(d.getLocation()) > 1.8) continue;
                d.remove();
                it.remove();
                secretsFound++;
                p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1f, 1.4f);
                broadcast("<light_purple>🔮 " + Msg.esc(p.getName()) + " hat ein Artefakt gefunden! <dim>(" + secretsFound + "/" + SECRETS + ")");
                if (secretsFound >= SECRETS) secretReward(z, p);
                break;
            }
        }
    }

    private void secretReward(ZPlayer z, Player p) {
        z.secret = true;
        for (ZPlayer o : players.values()) o.addGold(1000);
        Weapon wonder = Weapon.get("strahlenkanone");
        int own = wonder == null ? -1 : z.find(wonder);
        if (own > 0) {
            z.slots[own].refill();
            renderInventory(z);
        } else if (wonder != null && !giveWeapon(z, p, wonder, 0)) {
            // Hände voll und Messer gehalten → erste Schusswaffe ersetzen, damit die Belohnung nicht verfällt
            p.getInventory().setHeldItemSlot(1);
            giveWeapon(z, p, wonder, 0);
        }
        broadcast("<gradient:#B45CFF:#7CFF9B><b>🔮 GEHEIMNIS GELÜFTET!</b></gradient> <mut>+1.000 Gold für alle, "
                + Msg.esc(p.getName()) + " erhält die Strahlenkanone!");
        playSound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f);
        world().strikeLightningEffect(p.getLocation());
    }

    private void clearSecrets() {
        for (var d : secrets) d.remove();
        secrets.clear();
    }

    // ── Themen-Abstimmung ────────────────────────────────────────────
    private final Map<UUID, String> themeVotes = new HashMap<>();

    // ── Admin-Werkzeuge ──────────────────────────────────────────────
    public static final Set<UUID> GOD = new HashSet<>();

    /** Aktuelle Runde sofort beenden. */
    public void adminSkip() {
        if (state != State.RUNNING) return;
        horde.clear();
        roundCleared();
    }

    /** Zu Runde n springen (nächste Runde = n). */
    public void adminRound(int n) {
        if (state != State.RUNNING) return;
        horde.clear();
        round = Math.max(0, n - 1);
        nextRoundAt = Bukkit.getCurrentTick() + 40;
        broadcast("<acc>⚙ Admin: weiter mit Runde " + n);
    }

    public void adminPower() {
        if (power) return;
        power = true;
        horde.powerOn();
        broadcast("<acc>⚙ Admin: Strom eingeschaltet.");
    }

    public int adminSpawn(String mob, Location at, int n) {
        int c = 0;
        for (int i = 0; i < n; i++) if (horde.summon(mob, at.clone().add(randomOffset(1.5))) != null) c++;
        return c;
    }

    /** Darf Schwierigkeit/Challenge festlegen: erster Spieler oder zombies.difficulty. */
    public boolean chooser(Player p) {
        if (p.hasPermission("zombies.difficulty")) return true;
        var it = players.values().iterator();
        return it.hasNext() && it.next().id.equals(p.getUniqueId());
    }

    public void voteTheme(Player p, Theme t) {
        themeVotes.put(p.getUniqueId(), t.id);
        broadcast("<mut>" + Msg.esc(p.getName()) + " stimmt für <txt>" + Msg.esc(t.name) + " <dim>(" + votesFor(t.id) + " Stimmen)");
    }

    public int votesFor(String themeId) {
        int n = 0;
        for (String v : themeVotes.values()) if (v.equals(themeId)) n++;
        return n;
    }

    private void applyThemeVotes() {
        if (themeVotes.isEmpty()) return;
        Map<String, Integer> c = new HashMap<>();
        for (Map.Entry<UUID, String> e : themeVotes.entrySet()) if (players.containsKey(e.getKey())) c.merge(e.getValue(), 1, Integer::sum);
        String best = null;
        int bc = 0;
        for (var e : c.entrySet()) if (e.getValue() > bc || e.getValue() == bc && e.getKey().equals(theme.id)) {
            best = e.getKey();
            bc = e.getValue();
        }
        Theme t = best == null ? null : plugin.content().theme(best);
        if (t != null && t != theme) {
            theme = t;
            broadcast("<mut>Abstimmung: Thema <txt>" + Msg.esc(t.name) + " <dim>(" + bc + " Stimmen)");
        }
    }

    // ── Schnellchat ──────────────────────────────────────────────────
    public void quickChat(Player p, String text, String icon) {
        ZPlayer z = zp(p);
        if (z == null) return;
        long now = Bukkit.getCurrentTick();
        if (now - z.lastQuick < 30) return;
        z.lastQuick = now;
        broadcast("<acc>" + icon + " <txt>" + Msg.esc(p.getName()) + "<mut>: " + text);
        TextDisplay t = text(p.getLocation().add(0, 2.4, 0), "<acc><b>" + icon + " " + text);
        Bukkit.getScheduler().runTaskLater(plugin, t::remove, 60L);
        playSound(Sound.BLOCK_NOTE_BLOCK_HAT, 0.8f);
    }

    /** MVP-Wertung. */
    static double score(ZPlayer z) {
        return z.kills * 10 + z.damage / 20 + z.headshots * 2 + z.revives * 60 - z.downs * 25 + z.bestCombo * 3;
    }

    public void broadcast(String text) {
        for (ZPlayer z : players.values()) {
            Player p = z.player();
            if (p != null) Msg.send(p, text);
        }
        for (UUID id : spectators) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) Msg.send(p, "<dim>[👁] </dim>" + text);
        }
    }

    // ── Zuschauer ────────────────────────────────────────────────────

    public boolean isSpectator(Player p) {
        return spectators.contains(p.getUniqueId());
    }

    public int spectatorCount() {
        return spectators.size();
    }

    /** Als Zuschauer in die Partie (Zuschauermodus, mit Zahlentasten zu Spielern teleportieren). */
    public boolean spectate(Player p) {
        World w = world();
        Location to = map.spawn();
        if (w == null || to == null) return false;
        if (state == State.RUNNING) {
            for (ZPlayer z : players.values()) {
                Player o = z.player();
                if (o != null && z.alive()) {
                    to = o.getLocation().add(0, 1.5, 0);
                    break;
                }
            }
        }
        spectators.add(p.getUniqueId());
        resetPlayer(p);
        p.setGameMode(GameMode.SPECTATOR);
        p.teleport(to);
        p.setScoreboard(board);
        p.showBossBar(bar);
        Msg.send(p, "<info>👁 Du schaust <txt>" + Msg.esc(map.display) + "</txt> zu. "
                + "<click:run_command:'/zombies leave'><hover:show_text:'<mut>Zuschauen beenden'><bad>[Verlassen]</bad></hover></click> "
                + "<click:run_command:'/zombies maps'><hover:show_text:'<mut>Andere Map wählen'><pri>[Maps]</pri></hover></click>");
        p.sendActionBar(Msg.mm("<mut>Zahlentasten: zu Spielern springen"));
        sendTeleportButtons(p);
        return true;
    }

    public void unspectate(Player p) {
        if (!spectators.remove(p.getUniqueId())) return;
        p.hideBossBar(bar);
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        resetPlayer(p);
    }

    public void playSound(Sound s, float vol) {
        for (ZPlayer z : players.values()) {
            Player p = z.player();
            if (p != null) p.playSound(p.getLocation(), s, vol, 1f);
        }
    }

    public Vector randomOffset(double r) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        return new Vector(rnd.nextDouble(-r, r), 0, rnd.nextDouble(-r, r));
    }
}
