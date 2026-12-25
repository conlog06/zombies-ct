package de.crafterteam.zombies.game;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.content.Perk;
import de.crafterteam.zombies.content.Weapon;
import de.crafterteam.zombies.util.Items;
import de.crafterteam.zombies.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** Schießen, Nachladen & Spezialwaffen. Rechtsklick = Schuss, Linksklick = Nachladen. */
public final class Combat {

    private final ZombiesPlugin plugin;
    private boolean gunDamage;
    private final Map<java.util.UUID, long[]> popupBudget = new HashMap<>();

    public Combat(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    /** Wird während eines Waffentreffers gesetzt, damit der Nahkampf-Listener ihn nicht doppelt zählt. */
    public void gunDamage(boolean v) {
        gunDamage = v;
    }

    public boolean gunDamage() {
        return gunDamage;
    }

    // ── Items ────────────────────────────────────────────────────────

    public static String elementTag(String el) {
        return switch (el) {
            case "feuer" -> "<#FF7A2E>🔥";
            case "frost" -> "<#8FE3FF>❄";
            case "blitz" -> "<#FFE45C>⚡";
            case "gift" -> "<#9BE05A>☠";
            default -> "";
        };
    }

    public static String elementLore(String el) {
        return switch (el) {
            case "feuer" -> "<#FF7A2E>🔥 Veredelt: Feuer <dim>– setzt Gegner in Brand";
            case "frost" -> "<#8FE3FF>❄ Veredelt: Frost <dim>– verlangsamt Gegner stark";
            case "blitz" -> "<#FFE45C>⚡ Veredelt: Blitz <dim>– springt auf 2 nahe Gegner über";
            case "gift" -> "<#9BE05A>☠ Veredelt: Gift <dim>– Schaden über Zeit";
            default -> "";
        };
    }

    /** 3D-Waffen mit Skin-Varianten im Ressourcenpaket. */
    private static final java.util.Set<String> SKINNABLE = java.util.Set.of("pistole", "sturmgewehr", "schrotflinte", "praezisionsgewehr",
            "raketenwerfer", "flammenwerfer", "blitzschleuder", "frostkanone", "giftpfeilrohr", "wasserwerfer", "goldgraeber", "schockfaust", "strahlenkanone");

    /** Waffe mit Waffen-Skin (Kosmetik) des Besitzers. */
    public ItemStack weaponItem(WeaponSlot ws, int slot, org.bukkit.entity.Player owner) {
        ItemStack it = weaponItem(ws, slot);
        if (owner != null && SKINNABLE.contains(ws.weapon.id())) {
            String skin = plugin.cosmetics().weaponSkin(owner);
            if (skin != null) Items.model(it, ws.weapon.model(ws.level) + "_" + skin);
        }
        return it;
    }

    public ItemStack weaponItem(WeaponSlot ws, int slot) {
        Weapon w = ws.weapon;
        List<String> lore = new ArrayList<>();
        if (w.special() != Weapon.Special.MELEE && w.special() != Weapon.Special.PUNCH) {
            lore.add("<mut>Schaden: <txt>" + fmt(w.damage(ws.level)) + (w.pellets() > 1 ? " × " + w.pellets() : ""));
            lore.add("<mut>Magazin: <txt>" + w.clip(ws.level) + " <dim>· <mut>Munition: <txt>" + w.ammo(ws.level));
            lore.add("<mut>Feuerrate: <txt>" + fmt(w.fireDelay(ws.level) / 20.0) + "s <dim>· <mut>Nachladen: <txt>" + fmt(w.reload(ws.level) / 20.0) + "s");
            lore.add("<mut>Gold pro Treffer: <g>" + w.gold());
        } else lore.add("<mut>Schaden: <txt>" + fmt(w.damage(ws.level)) + " <dim>· <mut>Gold: <g>" + w.gold());
        String special = switch (w.special()) {
            case ROCKET -> "Explosion – trifft mehrere Gegner";
            case FLAME -> "Setzt Gegner in Brand";
            case ZAP -> "Blitz springt auf nahe Gegner über";
            case FROST -> "Durchschlägt & friert Gegner ein";
            case POISON -> "Vergiftet & verlangsamt";
            case SOAK -> "Dreifacher Schaden gegen Feuer-Gegner";
            case GOLD -> "Mehr Gold pro Treffer – 5 Stufen";
            case PUNCH -> "Schockwelle mit Rückstoß";
            default -> w.pierce() > 1 && w.pierce() < 99 ? "Kopfschuss durchschlägt " + w.pierce() + " Gegner" : "";
        };
        if (w.id().equals("strahlenkanone")) special = "✦ WUNDERWAFFE – durchschlägt jeden Gegner in der Linie";
        if (!special.isEmpty()) lore.add("<pri>" + special);
        if (ws.element != null) lore.add(elementLore(ws.element));
        if (w.usesAmmo()) {
            lore.add("");
            lore.add("<dim>Rechtsklick: Schießen · Linksklick: Nachladen");
        }
        String name = (w.id().equals("strahlenkanone") ? "<gradient:#7CFF9B:#B45CFF><b>" : ws.level > 0 ? "<ok><b>" : "<txt><b>") + w.displayName(ws.level) + "</b>"
                + (ws.element != null ? " " + elementTag(ws.element) : "");
        ItemStack it = Items.of(w.material(), name, lore.toArray(String[]::new));
        Items.model(it, w.model(ws.level));
        if (ws.level > 0) {
            var meta = it.getItemMeta();
            meta.setEnchantmentGlintOverride(true);
            it.setItemMeta(meta);
        }
        return Items.tag(it, "w" + slot);
    }

    private static String fmt(double d) {
        return d == Math.floor(d) ? String.valueOf((int) d) : String.format(java.util.Locale.GERMANY, "%.1f", d);
    }

    /** Munitionsanzeige: Level = Reserve, Balken = Magazin bzw. Nachlade-Fortschritt, Actionbar. */
    public void updateAmmo(ZPlayer z, Player p) {
        WeaponSlot ws = z.slot(p.getInventory().getHeldItemSlot());
        if (ws == null || !ws.weapon.usesAmmo()) {
            if (p.getLevel() != 0) p.setLevel(0);
            if (p.getExp() != 0) p.setExp(0);
            return;
        }
        long now = Bukkit.getCurrentTick();
        int clip = ws.weapon.clip(ws.level);
        if (p.getLevel() != ws.ammo) p.setLevel(ws.ammo);
        if (ws.reloading(now)) {
            float f = (float) (now - ws.reloadStart) / Math.max(1, ws.reloadEnd - ws.reloadStart);
            p.setExp(Math.max(0f, Math.min(0.999f, f)));
            p.sendActionBar(Msg.mm("<acc>Nachladen… " + Msg.bar(now - ws.reloadStart, ws.reloadEnd - ws.reloadStart, 20, "acc", "dim")));
        } else {
            float exp = Math.max(0f, Math.min(0.999f, ws.clip / (float) clip));
            if (Math.abs(p.getExp() - exp) > 0.001f) p.setExp(exp);
            if (ws.clip == 0 && ws.ammo == 0) p.sendActionBar(Msg.mm("<bad>Keine Munition! <mut>Kaufe Munition am Waffen-Shop."));
        }
    }

    // ── Schießen ─────────────────────────────────────────────────────

    public void shoot(Game g, ZPlayer z, Player p) {
        if (!z.alive()) return;
        int held = p.getInventory().getHeldItemSlot();
        WeaponSlot ws = z.slot(held);
        if (ws == null) return;
        Weapon w = ws.weapon;
        long now = Bukkit.getCurrentTick();
        if (w.special() == Weapon.Special.MELEE) return;
        if (now < ws.nextShot || ws.reloading(now)) return;
        int delay = w.fireDelay(ws.level);
        if (z.perks.contains(Perk.SCHNELLFEUER)) delay = Math.max(1, (int) Math.round(delay * 0.75));
        if (w.special() == Weapon.Special.PUNCH) {
            ws.nextShot = now + delay;
            punch(g, z, p, ws);
            return;
        }
        if (ws.clip <= 0) {
            if (ws.ammo > 0) reload(z, p, held);
            else p.playSound(p.getLocation(), Sound.BLOCK_DISPENSER_FAIL, 0.6f, 1.6f);
            return;
        }
        ws.clip--;
        ws.nextShot = now + delay;
        p.setCooldown(w.material(), delay);
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection();
        boolean aiming = p.isSneaking() && plugin.getConfig().getBoolean("weapons.aim", true);
        muzzle(p, eye, dir, w);
        switch (w.special()) {
            case ROCKET -> rocket(g, z, p, ws, eye, dir);
            case FLAME -> flame(g, z, p, ws, eye, dir);
            case ZAP -> zap(g, z, p, ws, eye, dir);
            default -> {
                int pellets = Math.max(1, w.pellets());
                Map<LivingEntity, double[]> agg = new HashMap<>();
                for (int i = 0; i < pellets; i++) {
                    Vector d = spread(dir, w.spread() * (aiming ? (pellets > 1 ? 0.6 : 0.25) : 1.0));
                    for (Hit h : trace(g, p, eye, d, w.range(), w.pierce(ws.level), w.special() == Weapon.Special.FROST, w.id().equals("strahlenkanone"))) {
                        double[] v = agg.computeIfAbsent(h.entity, k -> new double[2]);
                        v[0] += w.damage(ws.level);
                        if (h.head) v[1] = 1;
                    }
                }
                int gold = 0;
                for (Map.Entry<LivingEntity, double[]> e : agg.entrySet()) {
                    LivingEntity le = e.getKey();
                    boolean head = e.getValue()[1] > 0;
                    int perHit = w.gold() * (pellets > 1 ? Math.max(1, (int) Math.round(e.getValue()[0] / w.damage(ws.level))) : 1);
                    if (w.special() == Weapon.Special.FROST) {
                        le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 3, false, false));
                        if (le instanceof org.bukkit.entity.Mob mob) mob.setTarget(null);
                    }
                    if (w.special() == Weapon.Special.POISON) {
                        le.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 80, ws.level > 0 ? 2 : 1, false, true));
                        le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1, false, false));
                    }
                    gold += g.horde.hit(z, p, le, e.getValue()[0], head, ws, perHit);
                    if (head) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.4f, 2f);
                }
                if (gold > 0) p.playSound(p.getLocation(), Sound.ENTITY_ARROW_HIT_PLAYER, 0.35f, 1.4f);
            }
        }
        sound(p, w);
        if (ws.clip <= 0 && ws.ammo > 0) reload(z, p, held);
        updateAmmo(z, p);
    }

    public void reload(ZPlayer z, Player p, int slot) {
        WeaponSlot ws = z.slot(slot);
        if (ws == null || !ws.weapon.usesAmmo()) return;
        long now = Bukkit.getCurrentTick();
        int clip = ws.weapon.clip(ws.level);
        if (ws.reloading(now) || ws.clip >= clip || ws.ammo <= 0) return;
        int t = ws.weapon.reload(ws.level);
        ws.reloadStart = now;
        ws.reloadEnd = now + t;
        p.playSound(p.getLocation(), Sound.BLOCK_PISTON_CONTRACT, 0.5f, 1.8f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (z.slots[slot] != ws) return;
            int need = Math.min(clip - ws.clip, ws.ammo);
            ws.clip += need;
            ws.ammo -= need;
            Player pl = z.player();
            if (pl != null) {
                pl.playSound(pl.getLocation(), Sound.BLOCK_PISTON_EXTEND, 0.5f, 2f);
                updateAmmo(z, pl);
            }
        }, t);
    }

    private record Hit(LivingEntity entity, Vector pos, boolean head) {
    }

    private List<Hit> trace(Game g, Player p, Location eye, Vector dir, double range, int pierce, boolean frostTrail, boolean ray) {
        World w = eye.getWorld();
        double max = blockDistance(eye, dir, range);
        List<Hit> hits = new ArrayList<>();
        Set<Entity> done = new HashSet<>();
        for (int i = 0; i < Math.max(1, pierce); i++) {
            RayTraceResult r = w.rayTraceEntities(eye, dir, max, 0.15,
                    e -> e instanceof LivingEntity && !(e instanceof Player) && !done.contains(e) && g.horde.get(e) != null);
            if (r == null || !(r.getHitEntity() instanceof LivingEntity le)) break;
            done.add(le);
            Vector pos = r.getHitPosition();
            double scale = le.getHeight() / 1.95;
            boolean head = pos.getY() >= le.getEyeLocation().getY() - 0.3 * Math.max(0.5, scale);
            hits.add(new Hit(le, pos, head));
            if (!head && pierce < 99) break;   // normale Waffen: nur Kopfschüsse durchschlagen
        }
        double len = hits.isEmpty() ? max : Math.min(max, hits.get(hits.size() - 1).pos.distance(eye.toVector()));
        if (ray) {
            // Wunderwaffe: dicker grün-violetter Strahl
            Particle.DustOptions a = new Particle.DustOptions(Color.fromRGB(110, 255, 150), 1.2f);
            Particle.DustOptions b = new Particle.DustOptions(Color.fromRGB(180, 90, 255), 0.8f);
            for (double d = 1.0; d < len; d += 0.45) w.spawnParticle(Particle.DUST, eye.clone().add(dir.clone().multiply(d)), 1, 0.03, 0.03, 0.03, d % 0.9 < 0.45 ? a : b);
            for (Hit h : hits) w.spawnParticle(Particle.SONIC_BOOM, h.pos.toLocation(w), 1);
        } else if (frostTrail || !plugin.cosmetics().trail(p, w, eye, dir, len)) {
            Particle.DustOptions dust = new Particle.DustOptions(frostTrail ? Color.fromRGB(170, 230, 255) : Color.fromRGB(255, 230, 150), 0.6f);
            for (double d = 1.2; d < len; d += 0.9) w.spawnParticle(Particle.DUST, eye.clone().add(dir.clone().multiply(d)), 1, 0, 0, 0, dust);
        }
        return hits;
    }

    private static Vector spread(Vector dir, double s) {
        if (s <= 0) return dir.clone();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        return dir.clone().add(new Vector(r.nextGaussian() * s, r.nextGaussian() * s, r.nextGaussian() * s)).normalize();
    }

    private void rocket(Game g, ZPlayer z, Player p, WeaponSlot ws, Location eye, Vector dir) {
        World w = eye.getWorld();
        double max = blockDistance(eye, dir, ws.weapon.range());
        RayTraceResult r = w.rayTraceEntities(eye, dir, max, 0.3,
                e -> e instanceof LivingEntity && !(e instanceof Player) && g.horde.get(e) != null);
        Location impact = r == null ? eye.clone().add(dir.clone().multiply(Math.max(0, max - 0.3))) : r.getHitPosition().toLocation(w);
        double len = impact.distance(eye);
        for (double d = 1; d < len; d += 0.7) w.spawnParticle(Particle.SMOKE, eye.clone().add(dir.clone().multiply(d)), 1, 0, 0, 0, 0);
        w.spawnParticle(Particle.EXPLOSION, impact, 2, 0.4, 0.4, 0.4);
        w.playSound(impact, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.1f);
        double radius = ws.level > 0 ? 4.5 : 3.5;
        for (Entity e : w.getNearbyEntities(impact, radius, radius, radius)) {
            if (!(e instanceof LivingEntity le) || e instanceof Player || g.horde.get(e) == null) continue;
            double f = 1.0 - Math.min(0.6, le.getLocation().distance(impact) / (radius * 1.6));
            g.horde.hit(z, p, le, ws.weapon.damage(ws.level) * f, false, ws, ws.weapon.gold());
        }
    }

    private void flame(Game g, ZPlayer z, Player p, WeaponSlot ws, Location eye, Vector dir) {
        World w = eye.getWorld();
        double range = ws.weapon.range();
        for (double d = 1; d < range; d += 0.8) w.spawnParticle(Particle.FLAME, eye.clone().add(dir.clone().multiply(d)), 2, 0.15, 0.15, 0.15, 0.01);
        Location mid = eye.clone().add(dir.clone().multiply(range / 2));
        for (Entity e : w.getNearbyEntities(mid, range / 2, 2, range / 2)) {
            if (!(e instanceof LivingEntity le) || e instanceof Player || g.horde.get(e) == null) continue;
            Vector to = le.getLocation().add(0, 1, 0).toVector().subtract(eye.toVector());
            if (to.length() > range || to.normalize().dot(dir) < 0.85) continue;
            Horde.ZMob m = g.horde.get(le);
            if (m != null && !m.type.fireImmune()) le.setFireTicks(Math.max(le.getFireTicks(), ws.level > 0 ? 100 : 60));
            double dmg = ws.weapon.damage(ws.level) * (m != null && m.type.has("fire") ? 0.4 : 1.0);
            g.horde.hit(z, p, le, dmg, false, ws, ws.weapon.gold());
        }
    }

    private void zap(Game g, ZPlayer z, Player p, WeaponSlot ws, Location eye, Vector dir) {
        List<Hit> first = trace(g, p, eye, dir, ws.weapon.range(), 1, false, false);
        if (first.isEmpty()) return;
        int chain = ws.level > 0 ? 5 : 4;
        LivingEntity cur = first.get(0).entity;
        Set<LivingEntity> hit = new HashSet<>();
        double dmg = ws.weapon.damage(ws.level);
        for (int i = 0; i < chain && cur != null; i++) {
            hit.add(cur);
            g.horde.hit(z, p, cur, dmg, i == 0 && first.get(0).head, ws, ws.weapon.gold());
            LivingEntity next = null;
            double best = 16;
            for (Entity e : cur.getNearbyEntities(4, 3, 4)) {
                if (!(e instanceof LivingEntity le) || e instanceof Player || hit.contains(le) || g.horde.get(le) == null || le.isDead()) continue;
                double d = e.getLocation().distanceSquared(cur.getLocation());
                if (d < best) {
                    best = d;
                    next = le;
                }
            }
            if (next != null) arc(cur.getLocation().add(0, 1, 0), next.getLocation().add(0, 1, 0));
            cur = next;
            dmg *= 0.75;
        }
    }

    private void arc(Location a, Location b) {
        Vector d = b.toVector().subtract(a.toVector());
        double len = d.length();
        d.normalize();
        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(140, 230, 255), 0.8f);
        for (double i = 0; i < len; i += 0.35)
            a.getWorld().spawnParticle(Particle.DUST, a.clone().add(d.clone().multiply(i)).add(Math.random() * 0.2 - 0.1, Math.random() * 0.2 - 0.1, 0), 1, 0, 0, 0, dust);
    }

    private void punch(Game g, ZPlayer z, Player p, WeaponSlot ws) {
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().setY(0).normalize();
        Location c = p.getLocation().add(dir.clone().multiply(2.2));
        int max = ws.level > 0 ? 5 : 3, n = 0;
        p.getWorld().spawnParticle(Particle.SWEEP_ATTACK, c.clone().add(0, 1, 0), 3, 0.6, 0.3, 0.6);
        p.getWorld().playSound(c, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1f, 0.7f);
        for (Entity e : p.getWorld().getNearbyEntities(c, 2.2, 2, 2.2)) {
            if (n >= max || !(e instanceof LivingEntity le) || e instanceof Player || g.horde.get(e) == null) continue;
            n++;
            g.horde.hit(z, p, le, ws.weapon.damage(ws.level), false, ws, ws.weapon.gold());
            Horde.ZMob m = g.horde.get(le);
            if (!le.isDead() && (m == null || !m.type.has("kb-immune"))) le.setVelocity(dir.clone().multiply(1.4).setY(0.45));
        }
    }

    private static void sound(Player p, Weapon w) {
        World world = p.getWorld();
        Location l = p.getLocation();
        switch (w.id()) {
            case "pistole" -> world.playSound(l, Sound.ENTITY_IRON_GOLEM_HURT, 0.5f, 2f);
            case "sturmgewehr" -> world.playSound(l, Sound.ENTITY_IRON_GOLEM_HURT, 0.4f, 1.6f);
            case "schrotflinte" -> world.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 0.35f, 1.8f);
            case "praezisionsgewehr" -> world.playSound(l, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.9f, 0.6f);
            case "raketenwerfer" -> world.playSound(l, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 0.6f);
            case "flammenwerfer" -> world.playSound(l, Sound.ITEM_FIRECHARGE_USE, 0.25f, 1.3f);
            case "blitzschleuder" -> world.playSound(l, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.4f, 1.8f);
            case "frostkanone" -> world.playSound(l, Sound.BLOCK_GLASS_BREAK, 0.7f, 1.5f);
            case "giftpfeilrohr" -> world.playSound(l, Sound.ENTITY_ARROW_SHOOT, 0.7f, 1.6f);
            case "wasserwerfer" -> world.playSound(l, Sound.ENTITY_GENERIC_SPLASH, 0.4f, 1.6f);
            case "goldgraeber" -> world.playSound(l, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.6f, 1.2f);
            default -> world.playSound(l, Sound.ENTITY_IRON_GOLEM_HURT, 0.5f, 1.8f);
        }
    }

    // ── Verbesserungen: durchschießbare Blöcke, Zielen, Mündungsfeuer, Schadenszahlen ──

    /** Glas, Gitter, Laub, Barrieren usw. halten Kugeln nicht auf. */
    public static boolean shootThrough(org.bukkit.Material m) {
        String n = m.name();
        return m == org.bukkit.Material.BARRIER || m == org.bukkit.Material.IRON_BARS || m == org.bukkit.Material.LIGHT
                || n.contains("GLASS") || n.endsWith("_LEAVES") || n.endsWith("_CARPET") || n.contains("CHAIN")
                || n.endsWith("_SIGN") || n.endsWith("_BANNER") || n.equals("LADDER") || n.endsWith("VINE") || n.equals("COBWEB")
                || n.endsWith("_BUTTON") || n.equals("LEVER") || n.endsWith("TORCH") || n.endsWith("LANTERN") || n.equals("SCAFFOLDING");
    }

    /** Entfernung bis zum ersten Block, der Kugeln stoppt. */
    public double blockDistance(Location eye, Vector dir, double range) {
        World w = eye.getWorld();
        Location start = eye.clone();
        double travelled = 0;
        for (int i = 0; i < 10 && travelled < range; i++) {
            RayTraceResult r = w.rayTraceBlocks(start, dir, range - travelled, FluidCollisionMode.NEVER, true);
            if (r == null || r.getHitBlock() == null) return range;
            Block b = r.getHitBlock();
            double d = r.getHitPosition().distance(start.toVector());
            if (!shootThrough(b.getType())) return travelled + d;
            // hinter den Block springen
            Location next = r.getHitPosition().toLocation(w);
            double step = 0;
            while (step < 1.8 && next.getBlock().equals(b)) {
                next.add(dir.clone().multiply(0.1));
                step += 0.1;
            }
            travelled += d + step;
            start = next;
        }
        return Math.min(range, travelled);
    }

    /** Ducken = Zielen: Zoom (FOV) und weniger Streuung; das Präzisionsgewehr zoomt stärker. */
    public void aimZoom(ZPlayer z, Player p) {
        if (!plugin.getConfig().getBoolean("weapons.aim", true) || !p.isSneaking()) return;
        WeaponSlot ws = z.slot(p.getInventory().getHeldItemSlot());
        if (ws == null || !ws.weapon.usesAmmo()) return;
        int amp = ws.weapon.id().equals("praezisionsgewehr") ? 4 : 1;
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 8, amp, true, false, false));
    }

    private void muzzle(Player p, Location eye, Vector dir, Weapon w) {
        Vector right = dir.clone().crossProduct(new Vector(0, 1, 0));
        if (right.lengthSquared() < 0.01) right = new Vector(1, 0, 0);
        right.normalize();
        Location m = eye.clone().add(dir.clone().multiply(1.1)).add(right.multiply(0.33)).add(0, -0.22, 0);
        World world = eye.getWorld();
        switch (w.special()) {
            case FLAME -> {
            }
            case FROST -> world.spawnParticle(Particle.SNOWFLAKE, m, 3, 0.03, 0.03, 0.03, 0.01);
            case ZAP -> world.spawnParticle(Particle.ELECTRIC_SPARK, m, 4, 0.05, 0.05, 0.05, 0.05);
            case SOAK -> world.spawnParticle(Particle.SPLASH, m, 6, 0.05, 0.05, 0.05, 0.1);
            default -> {
                world.spawnParticle(Particle.SMALL_FLAME, m, 2, 0.02, 0.02, 0.02, 0.005);
                world.spawnParticle(Particle.SMOKE, m, 2, 0.02, 0.02, 0.02, 0.01);
            }
        }
    }

    /** Schwebende Schadenszahl – nur der Schütze sieht sie. */
    public void popup(Player p, Location at, double dmg, boolean head, boolean kill) {
        if (!plugin.getConfig().getBoolean("weapons.damage-numbers", true)) return;
        // höchstens 6 Zahlen pro Spieler und halber Sekunde (Flammenwerfer, Schrot …)
        long tick = Bukkit.getCurrentTick() / 10;
        long[] c = popupBudget.computeIfAbsent(p.getUniqueId(), k -> new long[2]);
        if (c[0] != tick) {
            c[0] = tick;
            c[1] = 0;
        }
        if (++c[1] > 6 && !kill) return;
        String n = dmg >= 10 ? String.valueOf((int) Math.round(dmg)) : String.format(java.util.Locale.GERMANY, "%.1f", dmg);
        String text = kill ? "<blood><b>☠ " + n : head ? "<acc><b>✦ " + n : "<txt>" + n;
        Location l = at.clone().add((Math.random() - 0.5) * 0.5, 0.2 + Math.random() * 0.3, (Math.random() - 0.5) * 0.5);
        TextDisplay t = l.getWorld().spawn(l, TextDisplay.class, e -> {
            e.text(Msg.mm(text));
            e.setBillboard(Display.Billboard.CENTER);
            e.setPersistent(false);
            e.setVisibleByDefault(false);
            e.setShadowed(true);
            e.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            e.setTeleportDuration(2);
        });
        p.showEntity(plugin, t);
        new org.bukkit.scheduler.BukkitRunnable() {
            int i;

            @Override
            public void run() {
                if (++i > 12 || !t.isValid()) {
                    t.remove();
                    cancel();
                    return;
                }
                t.teleport(t.getLocation().add(0, 0.07, 0));
            }
        }.runTaskTimer(plugin, 1L, 1L);
        if (kill) p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.45f, 0.7f);
    }
}
