package de.crafterteam.zombies.game;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.content.MobType;
import de.crafterteam.zombies.content.Perk;
import de.crafterteam.zombies.content.Theme;
import de.crafterteam.zombies.map.ZMap;
import de.crafterteam.zombies.util.Items;
import de.crafterteam.zombies.util.Loc;
import de.crafterteam.zombies.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.PigZombie;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;
import org.bukkit.entity.SmallFireball;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Gegner einer Partie: Wellen spawnen, Barrikaden einreißen, Ziele wählen, Fähigkeiten & Bosse. */
public final class Horde {

    private static final Set<String> HUMANOID = Set.of("ZOMBIE", "HUSK", "DROWNED", "ZOMBIE_VILLAGER", "SKELETON", "STRAY",
            "WITHER_SKELETON", "BOGGED", "ZOMBIFIED_PIGLIN", "PIGLIN", "PIGLIN_BRUTE");

    /** Ein lebender Gegner. */
    public static final class ZMob {
        public final LivingEntity entity;
        public final MobType type;
        ZMap.Window window;
        Location front, inside;
        boolean entered, shield;
        int breakProgress;
        long spawned, lastNear, nextPath, climbAt;
        boolean glowing, elite;
        /** Minecraft erlaubt höchstens 1024 Leben – darüber hinaus zählt Schaden entsprechend weniger. */
        double tough = 1;
        int shownHp = -1;
        Location lastPos;
        long lastMoved;
        final Map<String, Long> next = new HashMap<>();

        ZMob(LivingEntity entity, MobType type) {
            this.entity = entity;
            this.type = type;
        }
    }

    private record Trail(Location loc, long expires) {
    }

    private final ZombiesPlugin plugin;
    private final Game game;
    private final Map<UUID, ZMob> mobs = new HashMap<>();
    private final Deque<String> queue = new ArrayDeque<>();
    private final List<Trail> trails = new ArrayList<>();
    private int total, round;
    private long nextSpawn, roundStart;

    public Horde(ZombiesPlugin plugin, Game game) {
        this.plugin = plugin;
        this.game = game;
    }

    // ── Abfragen ─────────────────────────────────────────────────────

    public int remaining() {
        return queue.size() + mobs.size();
    }

    public int total() {
        return total;
    }

    public ZMob get(Entity e) {
        return e == null ? null : mobs.get(e.getUniqueId());
    }

    public MobType type(LivingEntity e) {
        ZMob m = get(e);
        return m == null ? null : m.type;
    }

    public LivingEntity boss() {
        for (ZMob m : mobs.values()) if (m.type.boss && m.entity.isValid()) return m.entity;
        return null;
    }

    public boolean isGlowingLast(LivingEntity e) {
        ZMob m = get(e);
        return m != null && (m.glowing || m.elite);
    }

    public boolean attackingWindow(ZMap.Window w) {
        for (ZMob m : mobs.values()) {
            if (m.entered || m.window != w || m.front == null) continue;
            if (m.entity.getLocation().distanceSquared(m.front) < 4.5) return true;
        }
        return false;
    }

    // ── Runden ───────────────────────────────────────────────────────

    public void startRound(int round) {
        this.round = round;
        elitesThisRound = 0;
        cacheConfig();
        queue.clear();
        List<String> normal = new ArrayList<>();
        List<String> bosses = new ArrayList<>();
        // weniger Gegner bei 1–2 Spielern (config scaling), ab 3 normal
        double countMult = (game.scale("mobs") + plugin.getConfig().getDouble("game.extra-mobs-per-player", 0.0) * Math.max(0, game.playerCount() - 3))
                * game.easy("mobs") * (game.weekly(Game.Weekly.HORDE) ? 2.0 : 1.0);
        for (Theme.Entry e : game.theme.wave(round, plugin.content().mobs())) {
            MobType t = plugin.content().mob(e.mob());
            if (t == null) {
                plugin.getLogger().warning("Unbekannter Gegner in Runde " + round + ": " + e.mob());
                continue;
            }
            int n = t.boss ? e.count() : Math.max(1, (int) Math.round(e.count() * countMult));
            for (int i = 0; i < n; i++) (t.boss ? bosses : normal).add(t.id);
        }
        // Sonderrunden
        Game.Special sp = game.special();
        if (sp == Game.Special.KOETER && plugin.content().mob("koeter") != null && !normal.isEmpty()) {
            int n = (int) Math.round(normal.size() * 1.25);
            normal.clear();
            for (int i = 0; i < n; i++) normal.add("koeter");
        } else if (sp == Game.Special.RIESEN && normal.size() > 2) {
            normal.subList(0, normal.size() / 2).clear();
        }
        Collections.shuffle(normal);
        // Bosse erscheinen nach gut der Hälfte der Welle
        int at = (int) (normal.size() * 0.55);
        normal.addAll(Math.min(at, normal.size()), bosses);
        queue.addAll(normal);
        total = queue.size();
        nextSpawn = Bukkit.getCurrentTick() + 40;
        roundStart = Bukkit.getCurrentTick();
        if (!bosses.isEmpty()) {
            for (String b : bosses) {
                MobType t = plugin.content().mob(b);
                game.broadcast("<blood><b>⚠ Boss-Runde!</b> <txt>" + (t == null ? b : t.name) + " <mut>naht …");
            }
        }
    }

    // Performance: Config-Werte pro Runde zwischenspeichern statt jeden Tick pro Gegner zu lesen
    private int cBreakTicks = 18, cStuck = 45, cGlowAt = 3, cMaxAlive = 24, cSpawnInterval = 12;
    private double cSpawnRange = 40, cEliteChance = 0.03, cEliteHealth = 4;
    private int cEliteFrom = 5, cEliteMax = 1;
    private final Map<String, Location> spawnCache = new HashMap<>();

    private void cacheConfig() {
        var c = plugin.getConfig();
        cBreakTicks = c.getInt("game.break-ticks", 18);
        cStuck = c.getInt("game.stuck-seconds", 45);
        cGlowAt = c.getInt("game.glow-last", 3);
        cMaxAlive = c.getInt("game.max-alive", 24);
        cSpawnInterval = c.getInt("game.spawn-interval", 12);
        cSpawnRange = c.getDouble("game.spawn-range", 40);
        cEliteFrom = c.getInt("elite.from-round", 5);
        cEliteMax = c.getInt("elite.max-per-round", 1);
        cEliteChance = c.getDouble("elite.chance", 0.03);
        cEliteHealth = c.getDouble("elite.health", 4);
        spawnCache.clear();
    }

    private Location spawnLoc(World w, ZMap.Window win) {
        return spawnCache.computeIfAbsent(win.id, k -> Loc.parse(w, win.spawn)).clone();
    }

    public void tick(long now) {
        World w = game.world();
        if (w == null) return;
        // ungültige (z. B. explodierte Creeper) austragen
        Iterator<ZMob> it = mobs.values().iterator();
        boolean removed = false;
        while (it.hasNext()) {
            ZMob m = it.next();
            if (!m.entity.isValid() || m.entity.isDead()) {
                it.remove();
                removed = true;
            }
        }
        spawnTick(now);
        List<ZPlayer> alive = game.alivePlayers();
        for (ZMob m : new ArrayList<>(mobs.values())) {
            if (game.state() != Game.State.RUNNING) return;   // Partie kann mitten im Durchlauf enden
            if (m.entity.isValid()) ai(m, alive, now);
        }
        tickTrails(now, alive);
        // die letzten Gegner leuchten, damit man sie findet
        int glowAt = cGlowAt;
        boolean glow = queue.isEmpty() && mobs.size() <= glowAt && now - roundStart > 20 * 30;
        if (glow && !mobs.isEmpty()) game.lastMobs();
        for (ZMob m : mobs.values()) if (m.glowing != glow) {
            m.glowing = glow;
            m.entity.setGlowing(glow || m.elite);
        }
        if (removed) checkCleared();
    }

    private void spawnTick(long now) {
        if (queue.isEmpty() || now < nextSpawn) return;
        int maxAlive = (int) Math.round((cMaxAlive + 4 * Math.max(0, game.playerCount() - 1)) * game.scale("max-alive") * game.easy("mobs"));
        int per = 1 + round / 12;
        for (int i = 0; i < per && !queue.isEmpty() && mobs.size() < maxAlive; i++) {
            MobType t = plugin.content().mob(queue.peekFirst());
            if (t == null) {
                queue.pollFirst();
                continue;
            }
            ZMap.Window win = pickWindow();
            if (win == null) return;
            queue.pollFirst();
            if (t.boss || t.has("stationary")) spawnInside(t, win);
            else spawnAt(t, win);
        }
        nextSpawn = now + Math.max(4, Math.round((cSpawnInterval - round / 5) * game.easy("spawn-interval")));
    }

    private ZMap.Window pickWindow() {
        World w = game.world();
        List<ZMap.Window> open = new ArrayList<>();
        for (ZMap.Window win : game.map.windows.values()) if (game.roomOpen(win.room) && win.spawn != null) open.add(win);
        if (open.isEmpty()) return null;
        List<ZMap.Window> near = new ArrayList<>();
        List<ZPlayer> alive = game.alivePlayers();
        double range = cSpawnRange;
        for (ZMap.Window win : open) {
            Location s = spawnLoc(w, win);
            for (ZPlayer z : alive) {
                Player p = z.player();
                if (p.getWorld() == w && p.getLocation().distanceSquared(s) < range * range) {
                    near.add(win);
                    break;
                }
            }
        }
        List<ZMap.Window> pool = near.isEmpty() ? open : near;
        return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
    }

    private void spawnAt(MobType t, ZMap.Window win) {
        World w = game.world();
        Location s = spawnLoc(w, win);
        ZMob m = spawn(t, s.clone().add(game.randomOffset(0.4)));
        if (m == null) return;
        m.window = win;
        Location c = win.center(w);
        Vector dir = s.toVector().subtract(c.toVector()).setY(0);
        if (dir.lengthSquared() < 0.01) dir = new Vector(1, 0, 0);
        m.front = c.clone().add(dir.normalize().multiply(1.1));
        m.front.setY(s.getY());
        m.inside = Loc.parse(w, win.inside);
        setFollow(m, 2);
        if (ThreadLocalRandom.current().nextInt(3) == 0) w.playSound(s, Sound.ENTITY_ZOMBIE_AMBIENT, 0.7f, 0.7f + (float) Math.random() * 0.3f);
    }

    private void spawnInside(MobType t, ZMap.Window win) {
        World w = game.world();
        Location in = Loc.parse(w, win.inside);
        if (in == null) in = win.center(w);
        ZMob m = spawn(t, in);
        if (m == null) return;
        m.entered = true;
        if (t.boss) {
            w.playSound(in, Sound.ENTITY_ENDER_DRAGON_GROWL, 2f, 0.7f);
            game.bossIntro(m);
        }
    }

    /** Zusätzlicher Gegner (Beschwörung, Teilung) – zählt zur Runde dazu. */
    public ZMob summon(String typeId, Location at) {
        MobType t = plugin.content().mob(typeId);
        // Obergrenze, damit Beschwörer in langen Partien den Server nicht vollstellen
        if (t == null || mobs.size() >= cMaxAlive * 2 + 12) return null;
        ZMob m = spawn(t, at);
        if (m != null) {
            m.entered = true;
            total++;
        }
        return m;
    }

    private ZMob spawn(MobType t, Location at) {
        Class<? extends Entity> cls = t.entity.getEntityClass();
        if (cls == null || !LivingEntity.class.isAssignableFrom(cls)) return null;
        boolean giant = game.special() == Game.Special.RIESEN && !t.boss;
        double hp = t.health(round, game.difficulty().health * (t.boss ? game.bossScale("health") : game.scale("health"))) * (giant ? 2.2 : 1.0)
                * (t.boss ? 1.0 : game.easy("health"));
        double dmg = t.damage * game.difficulty().damage * (t.boss ? game.bossScale("damage") : game.easy("damage"));
        Entity spawned = at.getWorld().spawn(at, cls, false, e -> {
            if (!(e instanceof LivingEntity le)) return;
            game.tagEntity(le);
            le.getPersistentDataContainer().set(plugin.mobKey(), PersistentDataType.STRING, t.id);
            le.setPersistent(false);
            le.setRemoveWhenFarAway(false);
            le.setCanPickupItems(false);
            attr(le, Attribute.MAX_HEALTH, hp);
            AttributeInstance mh = le.getAttribute(Attribute.MAX_HEALTH);
            le.setHealth(mh == null ? Math.min(hp, 20) : mh.getValue());
            attr(le, Attribute.ATTACK_DAMAGE, dmg);
            attr(le, Attribute.MOVEMENT_SPEED, t.has("stationary") ? 0 : t.speed * (game.special() == Game.Special.HETZJAGD && !t.boss ? 1.3 : 1.0)
                    * (game.weekly(Game.Weekly.HETZE) ? 1.35 : 1.0));
            if (t.has("stationary")) attr(le, Attribute.FLYING_SPEED, 0);
            attr(le, Attribute.FOLLOW_RANGE, 64);
            if (t.has("kb-immune") || t.boss) attr(le, Attribute.KNOCKBACK_RESISTANCE, 1);
            if (t.scale != 1.0 || giant) attr(le, Attribute.SCALE, t.scale * (giant ? 1.45 : 1.0));
            if (le instanceof Ageable a) {
                if (t.baby) a.setBaby();
                else a.setAdult();
            }
            if (le instanceof Zombie z) {
                z.setShouldBurnInDay(false);
                z.setCanBreakDoors(false);
            }
            if (le instanceof org.bukkit.entity.AbstractSkeleton sk) sk.setShouldBurnInDay(false);
            if (le instanceof PigZombie pz) pz.setAngry(true);
            if (le instanceof Wolf wolf) wolf.setAngry(true);
            if (le instanceof Slime sl) sl.setSize(Math.max(1, t.size));
            if (le instanceof Creeper c) c.setPowered(t.has("charged-explode"));
            if (t.has("invisible")) le.setInvisible(true);
            equip(le, t);
            le.setCustomNameVisible(true);
            le.customName(name(t, hp, hp));
        });
        if (!(spawned instanceof LivingEntity le)) return null;
        ZMob m = new ZMob(le, t);
        m.spawned = m.lastNear = Bukkit.getCurrentTick();
        m.shield = t.has("pumpkin-shield");
        AttributeInstance cap = le.getAttribute(Attribute.MAX_HEALTH);
        if (cap != null) m.tough = Math.max(1, hp / cap.getValue());
        mobs.put(le.getUniqueId(), m);
        maybeElite(m);
        return m;
    }

    // ── Elite-Gegner ─────────────────────────────────────────────────
    private int elitesThisRound;

    private void maybeElite(ZMob m) {
        if (m.type.boss || round < cEliteFrom || elitesThisRound >= cEliteMax) return;
        if (ThreadLocalRandom.current().nextDouble() >= cEliteChance) return;
        elitesThisRound++;
        m.elite = true;
        LivingEntity le = m.entity;
        AttributeInstance a = le.getAttribute(Attribute.MAX_HEALTH);
        if (a != null) {
            double want = a.getValue() * m.tough * cEliteHealth;
            a.setBaseValue(want);
            le.setHealth(a.getValue());
            m.tough = Math.max(1, want / a.getValue());
        }
        AttributeInstance sc = le.getAttribute(Attribute.SCALE);
        if (sc != null) sc.setBaseValue(sc.getBaseValue() * 1.2);
        AttributeInstance sp = le.getAttribute(Attribute.MOVEMENT_SPEED);
        if (sp != null) sp.setBaseValue(sp.getBaseValue() * 1.15);
        le.setGlowing(true);
        updateName(m);
        game.broadcast("<gold>★ Ein <b>Elite-" + Msg.esc(m.type.name) + "</b> ist aufgetaucht! <mut>Bonus-Gold für den Kill.");
        le.getWorld().playSound(le.getLocation(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1.2f, 0.8f);
    }

    // ── Köder ────────────────────────────────────────────────────────
    private Location decoy;
    private long decoyUntil;

    public void decoy(Location at, long until) {
        decoy = at;
        decoyUntil = until;
    }

    /** Läuft dieser Gegner gerade zum Köder? (dann keine Spieler als Ziel) */
    public boolean lured(Entity e) {
        if (decoy == null || Bukkit.getCurrentTick() >= decoyUntil) return false;
        ZMob m = get(e);
        return m != null && m.entered && !m.type.boss && e.getWorld() == decoy.getWorld() && e.getLocation().distanceSquared(decoy) < 22 * 22;
    }

    /** Leben für Anzeigen (inkl. Anteil über der Minecraft-Grenze). */
    public double shownHealth(LivingEntity e) {
        ZMob m = get(e);
        return e.getHealth() * (m == null ? 1 : m.tough);
    }

    public double tough(Entity e) {
        ZMob m = get(e);
        return m == null ? 1 : m.tough;
    }

    private void equip(LivingEntity le, MobType t) {
        EntityEquipment eq = le.getEquipment();
        if (eq == null) return;
        eq.clear();
        String tex = t.texture;
        if (!tex.isEmpty()) {
            if (HUMANOID.contains(t.entity.name())) {
                eq.setHelmet(t.has("pumpkin-shield") ? new ItemStack(Material.CARVED_PUMPKIN) : Items.skin(tex, EquipmentSlot.HEAD));
                if (!t.headOnly) {
                    eq.setChestplate(Items.skin(tex, EquipmentSlot.CHEST));
                    eq.setLeggings(Items.skin(tex, EquipmentSlot.LEGS));
                    eq.setBoots(Items.skin(tex, EquipmentSlot.FEET));
                }
            } else if (le instanceof Wolf) {
                eq.setItem(EquipmentSlot.BODY, Items.skin(tex, EquipmentSlot.BODY));
            }
        }
        if (t.weapon != Material.AIR) eq.setItemInMainHand(new ItemStack(t.weapon));
        eq.setHelmetDropChance(0f);
        eq.setChestplateDropChance(0f);
        eq.setLeggingsDropChance(0f);
        eq.setBootsDropChance(0f);
        eq.setItemInMainHandDropChance(0f);
    }

    private static void attr(LivingEntity le, Attribute a, double v) {
        AttributeInstance i = le.getAttribute(a);
        if (i != null) i.setBaseValue(v);
    }

    private static void setFollow(ZMob m, double range) {
        attr(m.entity, Attribute.FOLLOW_RANGE, range);
    }

    public net.kyori.adventure.text.Component name(MobType t, double hp, double max) {
        String col = t.boss ? "<acc><b>" : "<blood>";
        double f = max <= 0 ? 0 : hp / max;
        String hc = f > 0.6 ? "<ok>" : f > 0.3 ? "<acc>" : "<bad>";
        return Msg.mm(col + t.name + (t.boss ? "</b>" : "") + " " + hc + (int) Math.ceil(hp) + "<dim>❤");
    }

    public void updateName(ZMob m) {
        int hp = (int) Math.ceil(Math.max(0, m.entity.getHealth()) * m.tough);
        if (hp == m.shownHp) return;   // nur senden, wenn sich die Zahl ändert
        m.shownHp = hp;
        AttributeInstance a = m.entity.getAttribute(Attribute.MAX_HEALTH);
        var n = name(m.type, hp, (a == null ? 20 : a.getValue()) * m.tough);
        m.entity.customName(m.elite ? Msg.mm("<gold><b>★ Elite</b> ").append(n) : n);
    }

    // ── KI ───────────────────────────────────────────────────────────

    private void ai(ZMob m, List<ZPlayer> alive, long now) {
        LivingEntity e = m.entity;
        if (!(e instanceof Mob mob)) return;
        if (!m.entered) {
            int stage = m.window == null ? 0 : game.windowStage(m.window);
            if (stage > 0 && m.front != null) {
                if (e.getLocation().distanceSquared(m.front) < 3.2) {
                    m.breakProgress += 5;
                    int need = (int) (cBreakTicks * (m.type.has("fast-break") ? 0.4 : 1.0));
                    if (m.breakProgress >= need) {
                        m.breakProgress = 0;
                        game.breakWindow(m.window);
                    }
                    mob.lookAt(m.front);
                } else if (repath(m, mob, now)) {
                    m.nextPath = now + 20;
                    mob.getPathfinder().moveTo(m.front, 1.0);
                }
            } else if (m.inside != null) {
                if (repath(m, mob, now)) {
                    m.nextPath = now + 20;
                    mob.getPathfinder().moveTo(m.inside, 1.2);
                }
                if (e.getLocation().distanceSquared(m.inside) < 2.5) enter(m);
                else if (m.front != null && e.getLocation().distanceSquared(m.front) < 4.0) {
                    // Fenster offen, aber Gegner passt nicht durch (Sims, große Gegner) → kurz danach durchklettern
                    if (m.climbAt == 0) m.climbAt = now + 30;
                    else if (now >= m.climbAt) {
                        e.getWorld().spawnParticle(org.bukkit.Particle.BLOCK, e.getLocation().add(0, 1, 0), 12, 0.3, 0.5, 0.3,
                                org.bukkit.Material.OAK_PLANKS.createBlockData());
                        e.teleport(m.inside.clone().setDirection(m.inside.toVector().subtract(m.front.toVector())));
                        enter(m);
                    }
                }
            } else enter(m);
            if (now - m.spawned > 20L * cStuck && m.inside != null) {
                e.teleport(m.inside);
                enter(m);
            }
            return;
        }
        // drinnen: nächsten lebenden Spieler jagen – Ziel nur alle 4 Ticks neu suchen (versetzt pro Gegner)
        if (((now + e.getEntityId()) & 3) != 0) {
            if (((now + e.getEntityId()) & 1) == 0) abilities(m, mob, alive, now);
            return;
        }
        if (decoy != null && now < decoyUntil && decoy.getWorld() == e.getWorld() && e.getLocation().distanceSquared(decoy) < 22 * 22 && !m.type.boss) {
            // Köder: alle Gegner in der Nähe laufen hin
            mob.setTarget(null);
            if (now >= m.nextPath) {
                m.nextPath = now + 10;
                mob.getPathfinder().moveTo(decoy, 1.25);
            }
            return;
        }
        ZPlayer target = nearest(e.getLocation(), alive);
        if (target != null) {
            Player tp = target.player();
            if (mob.getTarget() == null || !(mob.getTarget() instanceof Player cur) || !isAlive(cur)) mob.setTarget(tp);
            if (e.getLocation().distanceSquared(tp.getLocation()) < 50 * 50) m.lastNear = now;
            unstick(m, e, tp, now);
        } else mob.setTarget(null);
        if (now - m.lastNear > 20L * 25) {
            // zu weit weg → an ein Fenster in Spielernähe zurücksetzen
            ZMap.Window win = pickWindow();
            if (win != null && win.inside != null) e.teleport(Loc.parse(game.world(), win.inside));
            m.lastNear = now;
        }
        abilities(m, mob, alive, now);
    }

    /** Neuen Weg suchen? Ohne Weg etwas früher, aber nie jeden Durchlauf (Wegsuche ist teuer). */
    private static boolean repath(ZMob m, Mob mob, long now) {
        return now >= m.nextPath || now + 10 >= m.nextPath && !mob.getPathfinder().hasPath();
    }

    /** Hängt ein Gegner 15 s an derselben Stelle fest, ohne sein Ziel zu sehen, kommt er durch ein anderes Fenster neu. */
    private void unstick(ZMob m, LivingEntity e, Player target, long now) {
        Location l = e.getLocation();
        if (m.lastPos == null || m.lastPos.getWorld() != l.getWorld() || m.lastPos.distanceSquared(l) > 2.25) {
            m.lastPos = l;
            m.lastMoved = now;
            return;
        }
        if (now - m.lastMoved < 300 || m.type.has("stationary") || l.distanceSquared(target.getLocation()) < 16 || e.hasLineOfSight(target)) return;
        ZMap.Window win = pickWindow();
        if (win != null && win.inside != null) e.teleport(Loc.parse(game.world(), win.inside));
        m.lastPos = null;
    }

    private void enter(ZMob m) {
        m.entered = true;
        setFollow(m, 64);
    }

    private boolean isAlive(Player p) {
        ZPlayer z = game.zp(p);
        return z != null && z.alive();
    }

    private ZPlayer nearest(Location l, List<ZPlayer> alive) {
        ZPlayer best = null;
        double bd = Double.MAX_VALUE;
        for (ZPlayer z : alive) {
            Player p = z.player();
            if (p.getWorld() != l.getWorld()) continue;
            double d = p.getLocation().distanceSquared(l);
            if (d < bd) {
                bd = d;
                best = z;
            }
        }
        return best;
    }

    public void retarget() {
        for (ZMob m : mobs.values()) {
            if (m.entity instanceof Mob mob && mob.getTarget() instanceof Player p && !isAlive(p)) mob.setTarget(null);
        }
    }

    public void roomOpened(String room) {
        // nichts zu tun – neue Fenster werden ab jetzt automatisch genutzt
    }

    public void powerOn() {
        for (ZMob m : mobs.values()) m.next.clear();
    }

    // ── Fähigkeiten ──────────────────────────────────────────────────

    private boolean ready(ZMob m, String key, double intervalTicks, long now) {
        Long n = m.next.get(key);
        if (n == null) {
            m.next.put(key, now + (long) (intervalTicks * (0.5 + Math.random() * 0.5)));
            return false;
        }
        if (now < n) return false;
        m.next.put(key, now + (long) (intervalTicks * game.bossScale("cooldown")));
        return true;
    }

    private void abilities(ZMob m, Mob mob, List<ZPlayer> alive, long now) {
        LivingEntity e = m.entity;
        World w = e.getWorld();
        for (MobType.Ability a : m.type.abilities) {
            switch (a.type()) {
                case "laser" -> {
                    if (!ready(m, a.type(), a.num(0, 60), now)) break;
                    if (mob.getTarget() instanceof Player p && isAlive(p) && e.hasLineOfSight(p) && p.getLocation().distance(e.getLocation()) < 18)
                        laser(e, p, a.num(1, 4));
                }
                case "laser-all" -> {
                    if (!ready(m, a.type(), a.num(0, 80), now)) break;
                    for (ZPlayer z : alive) {
                        Player p = z.player();
                        if (p.getLocation().distance(e.getLocation()) < 22 && e.hasLineOfSight(p)) laser(e, p, a.num(1, 6));
                    }
                }
                case "teleport" -> {
                    if (!ready(m, a.type(), a.num(0, 100), now)) break;
                    ZPlayer z = alive.isEmpty() ? null : alive.get(ThreadLocalRandom.current().nextInt(alive.size()));
                    if (z == null) break;
                    Location to = safeNear(z.player().getLocation(), 4);
                    if (to == null) break;
                    w.spawnParticle(Particle.PORTAL, e.getLocation().add(0, 1, 0), 40, 0.3, 0.8, 0.3);
                    e.teleport(to);
                    w.spawnParticle(Particle.PORTAL, to.clone().add(0, 1, 0), 40, 0.3, 0.8, 0.3);
                    w.playSound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 0.8f);
                }
                case "summon" -> {
                    if (!ready(m, a.type(), a.num(0, 160), now)) break;
                    int n = Math.max(1, (int) Math.round(a.num(2, 2) * game.bossScale("summons")));
                    for (int i = 0; i < n; i++) {
                        Location at = safeNear(e.getLocation(), 2);
                        summon(a.str(1, "streuner"), at == null ? e.getLocation() : at);
                    }
                    w.playSound(e.getLocation(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1f, 0.8f);
                }
                case "fireball" -> {
                    if (!ready(m, a.type(), a.num(0, 60), now)) break;
                    if (mob.getTarget() instanceof Player p && isAlive(p)) {
                        Vector dir = p.getEyeLocation().toVector().subtract(e.getEyeLocation().toVector()).normalize();
                        SmallFireball fb = e.launchProjectile(SmallFireball.class, dir.multiply(0.8));
                        fb.setIsIncendiary(false);
                        game.tagEntity(fb);
                    }
                }
                case "pulse-explode" -> {
                    if (!ready(m, a.type(), a.num(0, 50), now)) break;
                    w.spawnParticle(Particle.EXPLOSION, e.getLocation().add(0, 1, 0), 3, 0.6, 0.6, 0.6);
                    w.playSound(e.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.1f);
                    hurtAround(e, e.getLocation(), 4.5, a.num(1, 5));
                    String child = a.str(2, "");
                    int kids = Math.max(1, (int) Math.round(2 * game.bossScale("summons")));
                    if (!child.isEmpty()) for (int i = 0; i < kids; i++) summon(child, e.getLocation());
                }
                case "lightning" -> {
                    if (!ready(m, a.type(), a.num(0, 140), now)) break;
                    for (ZPlayer z : alive) {
                        Player p = z.player();
                        if (p.getLocation().distance(e.getLocation()) < 14) {
                            w.strikeLightningEffect(p.getLocation());
                            p.damage(a.num(1, 5) * game.difficulty().damage * game.bossScale("abilities"), e);
                        }
                    }
                }
                case "earthquake" -> {
                    if (!ready(m, a.type(), a.num(0, 100), now)) break;
                    w.playSound(e.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1.2f, 0.6f);
                    w.spawnParticle(Particle.BLOCK, e.getLocation(), 80, 4, 0.2, 4, Material.DIRT.createBlockData());
                    for (ZPlayer z : alive) {
                        Player p = z.player();
                        if (p.getLocation().distance(e.getLocation()) < 9) {
                            p.setVelocity(p.getVelocity().add(new Vector(0, 0.9, 0)));
                            p.damage(3 * game.difficulty().damage * game.bossScale("abilities"), e);
                        }
                    }
                }
                case "frost-nova" -> {
                    if (!ready(m, a.type(), a.num(0, 120), now)) break;
                    double r = a.num(1, 6), d = a.num(2, 4);
                    Location c = e.getLocation();
                    w.playSound(c, Sound.BLOCK_GLASS_BREAK, 1.5f, 0.6f);
                    w.playSound(c, Sound.ENTITY_PLAYER_HURT_FREEZE, 1.2f, 0.8f);
                    for (double ang = 0; ang < Math.PI * 2; ang += Math.PI / 16)
                        w.spawnParticle(Particle.SNOWFLAKE, c.clone().add(Math.cos(ang) * r, 0.3, Math.sin(ang) * r), 2, 0.1, 0.2, 0.1, 0.01);
                    w.spawnParticle(Particle.ITEM_SNOWBALL, c.clone().add(0, 1, 0), 40, r / 2, 0.5, r / 2, 0.1);
                    for (ZPlayer z : alive) {
                        Player p = z.player();
                        if (p == null || p.getWorld() != w || p.getLocation().distance(c) > r) continue;
                        p.damage(d * game.difficulty().damage * game.bossScale("abilities"), e);
                        p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, 60, 2, false, true));
                        p.setFreezeTicks(Math.min(p.getMaxFreezeTicks(), p.getFreezeTicks() + 120));
                    }
                }
                case "fire-trail" -> {
                    if (e.getVelocity().lengthSquared() > 0.001 || ThreadLocalRandom.current().nextBoolean())
                        trails.add(new Trail(e.getLocation(), now + 60));
                }
                default -> {
                }
            }
        }
    }

    private void laser(LivingEntity from, Player to, double dmg) {
        Location a = from.getEyeLocation();
        Vector d = to.getEyeLocation().toVector().subtract(a.toVector());
        double len = d.length();
        d.normalize();
        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(80, 255, 230), 1.1f);
        for (double i = 0; i < len; i += 0.4) from.getWorld().spawnParticle(Particle.DUST, a.clone().add(d.clone().multiply(i)), 1, 0, 0, 0, dust);
        from.getWorld().playSound(a, Sound.ENTITY_GUARDIAN_ATTACK, 0.8f, 1.4f);
        to.damage(dmg * game.difficulty().damage * game.bossScale("abilities"), from);
    }

    private void hurtAround(LivingEntity source, Location l, double r, double dmg) {
        for (ZPlayer z : game.alivePlayers()) {
            Player p = z.player();
            if (p.getWorld() == l.getWorld() && p.getLocation().distance(l) < r) p.damage(dmg * game.difficulty().damage * game.bossScale("abilities"), source);
        }
    }

    private Location safeNear(Location around, double r) {
        for (int i = 0; i < 10; i++) {
            Location l = around.clone().add(game.randomOffset(r));
            if (l.getBlock().isPassable() && l.clone().add(0, 1, 0).getBlock().isPassable() && !l.clone().add(0, -1, 0).getBlock().isPassable())
                return l;
        }
        return null;
    }

    private void tickTrails(long now, List<ZPlayer> alive) {
        Iterator<Trail> it = trails.iterator();
        while (it.hasNext()) {
            Trail t = it.next();
            if (now >= t.expires) {
                it.remove();
                continue;
            }
            t.loc.getWorld().spawnParticle(Particle.FLAME, t.loc.clone().add(0, 0.15, 0), 3, 0.25, 0.05, 0.25, 0.01);
            for (ZPlayer z : alive) {
                Player p = z.player();
                if (p.getWorld() == t.loc.getWorld() && p.getLocation().distanceSquared(t.loc) < 0.9) p.setFireTicks(Math.max(p.getFireTicks(), 60));
            }
        }
        if (trails.size() > 300) trails.subList(0, trails.size() - 300).clear();
    }

    // ── Treffer & Tod ────────────────────────────────────────────────

    /**
     * Schaden durch einen Spieler. @return verdientes Gold (0 = kein Treffer)
     */
    private boolean chaining;

    /** Veredelungs-Effekte (Veredler-Maschine). */
    private void element(Player p, LivingEntity e, String el, double dmg) {
        var w = e.getWorld();
        switch (el) {
            case "feuer" -> {
                if (!e.isDead()) e.setFireTicks(Math.max(e.getFireTicks(), 80));
                w.spawnParticle(Particle.FLAME, e.getLocation().add(0, 1, 0), 6, 0.2, 0.4, 0.2, 0.02);
            }
            case "frost" -> {
                if (!e.isDead()) e.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, 60, 2, false, false));
                w.spawnParticle(Particle.SNOWFLAKE, e.getLocation().add(0, 1, 0), 8, 0.3, 0.5, 0.3, 0.02);
            }
            case "gift" -> {
                if (!e.isDead()) e.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.POISON, 80, 1, false, false));
                w.spawnParticle(Particle.ITEM_SLIME, e.getLocation().add(0, 1, 0), 6, 0.3, 0.4, 0.3, 0.02);
            }
            case "blitz" -> {
                if (chaining) return;
                chaining = true;
                try {
                    int n = 0;
                    for (var en : e.getNearbyEntities(4, 3, 4)) {
                        if (n >= 2 || !(en instanceof LivingEntity le) || get(le) == null || le.isDead()) continue;
                        Location a = e.getLocation().add(0, 1, 0), b = le.getLocation().add(0, 1, 0);
                        var d = b.toVector().subtract(a.toVector());
                        double len = d.length();
                        d.normalize();
                        for (double t = 0; t < len; t += 0.4) w.spawnParticle(Particle.ELECTRIC_SPARK, a.clone().add(d.clone().multiply(t)), 1, 0, 0, 0, 0);
                        le.setNoDamageTicks(0);
                        plugin.combat().gunDamage(true);
                        try {
                            le.damage(dmg * 0.4 / tough(le), p);
                        } finally {
                            plugin.combat().gunDamage(false);
                        }
                        n++;
                    }
                } finally {
                    chaining = false;
                }
            }
            default -> {
            }
        }
    }

    public int hit(ZPlayer z, Player p, LivingEntity e, double dmg, boolean headshot, WeaponSlot ws, int goldBase) {
        ZMob m = get(e);
        if (m == null || e.isDead()) return 0;
        if (m.shield && headshot) {
            m.shield = false;
            EntityEquipment eq = e.getEquipment();
            if (eq != null) eq.setHelmet(m.type.texture.isEmpty() ? null : Items.skin(m.type.texture, EquipmentSlot.HEAD));
            e.getWorld().playSound(e.getLocation(), Sound.BLOCK_WOOD_BREAK, 1f, 0.8f);
            e.getWorld().spawnParticle(Particle.BLOCK, e.getEyeLocation(), 15, 0.2, 0.2, 0.2, Material.CARVED_PUMPKIN.createBlockData());
            return 1;
        }
        if (ws != null && ws.weapon.special() == de.crafterteam.zombies.content.Weapon.Special.SOAK && m.type.has("fire"))
            dmg *= ws.level > 0 ? 4 : 3;
        if (headshot) dmg *= plugin.getConfig().getDouble("game.headshot-multiplier", 1.25);
        if (game.instaKill() && !m.type.boss) dmg = e.getHealth() + 100;
        if (z.perks.contains(Perk.FLAMMENMUNITION) && !m.type.fireImmune()) e.setFireTicks(Math.max(e.getFireTicks(), 60));
        if (z.perks.contains(Perk.FROSTMUNITION)) e.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1, false, false));
        if (m.type.has("speed-when-hit")) e.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 1, false, false));
        if (m.type.has("charged-explode") && e instanceof Creeper c && !game.instaKill()) {
            c.explode();
            return 0;
        }
        e.setNoDamageTicks(0);
        if (game.weekly(Game.Weekly.GLASKANONE)) dmg *= 2;
        z.damage += Math.min(dmg, e.getHealth() * m.tough);
        double real = game.instaKill() && !m.type.boss ? dmg : dmg / m.tough;
        plugin.combat().gunDamage(true);
        try {
            e.damage(real, p);
        } finally {
            plugin.combat().gunDamage(false);
        }
        e.setNoDamageTicks(0);
        if (ws != null && ws.element != null) element(p, e, ws.element, dmg);
        if (!e.isDead()) updateName(m);
        if (dmg >= 2.5 || e.isDead()) plugin.combat().popup(p, e.getEyeLocation(), Math.min(dmg, 9999), headshot, e.isDead());
        if (!m.entered && e.isDead()) m.entered = true;
        double gold = goldBase * (headshot ? 1.5 : 1.0) * game.goldMultiplier();
        if (ws != null && ws.weapon.special() == de.crafterteam.zombies.content.Weapon.Special.GOLD) gold *= 1.0 + 0.25 * (ws.level + 1);
        int g = (int) Math.round(gold);
        z.addGold(g);
        if (headshot) {
            z.headshots++;
            if (e.isDead()) {
                // Kopfschuss-Kill: Bonus-Gold + deutliches Feedback
                int bonus = (int) Math.round(plugin.getConfig().getInt("game.headshot-kill-gold", 10) * game.goldMultiplier());
                z.addGold(bonus);
                g += bonus;
                z.headshotKills++;
                p.playSound(p.getLocation(), Sound.ENTITY_ARROW_HIT_PLAYER, 0.6f, 1.6f);
                e.getWorld().spawnParticle(Particle.CRIT, e.getEyeLocation(), 12, 0.2, 0.2, 0.2, 0.3);
                p.sendActionBar(Msg.mm("<acc><b>✦ KOPFSCHUSS</b> <g>+" + bonus + " Gold"));
            }
        }
        return Math.max(1, g);
    }

    /** Nachkomme eines getöteten Gegners – war der noch draußen, muss auch der Nachkomme erst durchs Fenster. */
    private void child(ZMob parent, String type, Location at) {
        ZMob c = summon(type, at);
        if (c == null || parent.entered || parent.window == null) return;
        c.entered = false;
        c.window = parent.window;
        c.front = parent.front;
        c.inside = parent.inside;
        setFollow(c, 2);
    }

    /** Vom Listener bei EntityDeathEvent. @return true wenn es ein Gegner dieser Partie war */
    public boolean died(LivingEntity e, Player killer) {
        ZMob m = mobs.remove(e.getUniqueId());
        if (m == null) return false;
        Location l = e.getLocation();
        World w = l.getWorld();
        if (plugin.getConfig().getBoolean("atmosphere.gore", true))
            w.spawnParticle(Particle.BLOCK, l.clone().add(0, e.getHeight() * 0.6, 0), 18, 0.25, 0.35, 0.25, Material.REDSTONE_BLOCK.createBlockData());
        if (killer != null) {
            ZPlayer z = game.zp(killer);
            if (z != null && m.elite) {
                int bonus = (int) Math.round(plugin.getConfig().getInt("elite.gold", 200) * game.goldMultiplier());
                z.addGold(bonus);
                game.broadcast("<gold>★ " + Msg.esc(killer.getName()) + " hat den Elite-Gegner erledigt! <g>+" + bonus + " Gold");
                w.spawnParticle(Particle.TOTEM_OF_UNDYING, l.clone().add(0, 1, 0), 40, 0.4, 0.6, 0.4, 0.3);
            }
            if (z != null && m.type.boss) game.bossKilled(killer.getName(), m.type.name);
            if (z != null) {
                z.kills++;
                plugin.cosmetics().killEffect(killer, l);
                // Kill-Serie: mehrere Kills kurz hintereinander geben Bonus-Gold
                long now = Bukkit.getCurrentTick();
                z.combo = now - z.lastKill <= 60 ? z.combo + 1 : 1;
                z.bestCombo = Math.max(z.bestCombo, z.combo);
                z.lastKill = now;
                if (z.combo >= 3) {
                    int bonus = (int) Math.round(Math.min(z.combo, 15) * plugin.getConfig().getInt("game.combo-gold", 3) * game.goldMultiplier());
                    z.addGold(bonus);
                    killer.sendActionBar(Msg.mm("<acc><b>" + z.combo + "er-Serie!</b> <g>+" + bonus + " Gold"));
                    if (z.combo % 5 == 0) killer.playSound(killer.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.5f, 1.8f);
                }
            }
        }
        MobType.Ability a;
        if ((a = m.type.ability("explode-on-death")) != null) {
            w.spawnParticle(Particle.EXPLOSION, l.clone().add(0, 0.6, 0), 2);
            w.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.3f);
            hurtAround(e, l, a.num(0, 3.5), a.num(1, 3));
        }
        if ((a = m.type.ability("split")) != null) {
            for (int i = 0; i < (int) a.num(0, 3); i++) child(m, a.str(1, "lavafunke"), l.clone().add(game.randomOffset(0.6)));
        }
        if ((a = m.type.ability("spawn-on-death")) != null) child(m, a.str(0, "endermilbe"), l);
        if (m.type.boss) {
            game.broadcast("<acc><b>" + m.type.name + "</b> <ok>wurde besiegt!" + (killer != null ? " <mut>(" + Msg.esc(killer.getName()) + ")" : ""));
            game.playSound(Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f);
        } else game.maybeDrop(!m.entered && m.inside != null ? m.inside : l);   // draußen getötet → Power-up drinnen, sonst unerreichbar
        checkCleared();
        return true;
    }

    /** Gegner trifft Spieler (Nahkampf) – Berührungs-Fähigkeiten. */
    public void hitPlayer(LivingEntity mob, Player p) {
        ZMob m = get(mob);
        if (m == null) return;
        MobType.Ability a;
        if (m.type.has("fire-touch")) p.setFireTicks(Math.max(p.getFireTicks(), 80));
        if (m.type.has("wither-touch")) p.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 1));
        if (m.type.has("poison-touch")) p.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 60, 0));
        if ((a = m.type.ability("knockback-touch")) != null) {
            Vector v = p.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0);
            if (v.lengthSquared() > 0.01) p.setVelocity(v.normalize().multiply(a.num(0, 1.2)).setY(0.35));
        }
    }

    /** Pfeil eines Gegners trifft Spieler. */
    public void arrowHit(LivingEntity shooter, Player p) {
        ZMob m = get(shooter);
        if (m == null) return;
        MobType.Ability a = m.type.ability("arrow-summon");
        if (a != null && ThreadLocalRandom.current().nextDouble() < a.num(1, 0.5)) summon(a.str(0, "silberfisch"), p.getLocation());
    }

    public void dragonBlast(Location center, double r) {
        for (ZMob m : new ArrayList<>(mobs.values())) {
            LivingEntity e = m.entity;
            if (e.getWorld() != center.getWorld() || e.getLocation().distance(center) > r) continue;
            if (m.type.boss) {
                AttributeInstance a = e.getAttribute(Attribute.MAX_HEALTH);
                e.damage(a == null ? 50 : a.getValue() * 0.15);
                updateName(m);
            } else {
                e.getWorld().spawnParticle(Particle.FLAME, e.getLocation().add(0, 1, 0), 15, 0.3, 0.5, 0.3, 0.02);
                e.setHealth(0);
            }
        }
    }

    private void checkCleared() {
        if (queue.isEmpty() && mobs.isEmpty() && total > 0) {
            total = 0;
            game.roundCleared();
        }
    }

    public void clear() {
        for (ZMob m : mobs.values()) m.entity.remove();
        mobs.clear();
        queue.clear();
        trails.clear();
        decoy = null;
        total = 0;
        // Reste (z. B. nach Absturz) in der Map-Welt entfernen
        World w = game.world();
        if (w != null) for (LivingEntity le : w.getLivingEntities()) {
            Integer gid = le.getPersistentDataContainer().get(plugin.gameKey(), PersistentDataType.INTEGER);
            if (gid != null && gid == game.id && !(le instanceof Player)) le.remove();
        }
    }
}
