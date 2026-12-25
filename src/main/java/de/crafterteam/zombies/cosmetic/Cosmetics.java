package de.crafterteam.zombies.cosmetic;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Kosmetik für LobbySystem-Coins: Kill-Effekte und Schuss-Spuren.
 * Besitz & Auswahl: plugins/Zombies/cosmetics.yml. Preise: config cosmetics.prices.&lt;id&gt;.
 */
public final class Cosmetics {

    public enum Category {
        KILL("Kill-Effekt"), TRAIL("Schuss-Spur"), DEATH("Fall-Effekt"), HAT("Leichen-Hut"), SKIN("Waffen-Skin");
        public final String display;

        Category(String d) {
            display = d;
        }
    }

    public enum Cosmetic {
        HERZEN(Category.KILL, "Herzen", Material.RED_DYE, 1500, "Kleine Herzen steigen auf"),
        NOTEN(Category.KILL, "Notenregen", Material.NOTE_BLOCK, 1500, "Ein kleines Ständchen"),
        TINTE(Category.KILL, "Tintenwolke", Material.INK_SAC, 2000, "Schwarze Tinte spritzt"),
        SEELEN(Category.KILL, "Seelenflug", Material.SOUL_LANTERN, 3000, "Die Seele entweicht"),
        KONFETTI(Category.KILL, "Konfetti", Material.PINK_DYE, 3500, "Bunte Party bei jedem Kill"),
        BLITZ(Category.KILL, "Blitzschlag", Material.LIGHTNING_ROD, 5000, "Funken & Donnergrollen"),
        FEUERWERK(Category.KILL, "Feuerwerk", Material.FIREWORK_ROCKET, 6000, "Ein kleines Feuerwerk"),

        SCHNEE(Category.TRAIL, "Schneespur", Material.SNOWBALL, 1500, "Kalte Flocken"),
        FLAMME(Category.TRAIL, "Flammenspur", Material.BLAZE_POWDER, 2500, "Heiße Geschosse"),
        ENDSTAB(Category.TRAIL, "Lichtstrahl", Material.END_ROD, 3000, "Helle Lichtspur"),
        SEELENFEUER(Category.TRAIL, "Seelenfeuer", Material.SOUL_TORCH, 3500, "Blaues Geisterfeuer"),
        HERZSPUR(Category.TRAIL, "Herzspur", Material.PINK_TULIP, 4000, "Schießen mit Liebe"),
        REGENBOGEN(Category.TRAIL, "Regenbogen", Material.PRISMARINE_CRYSTALS, 6000, "Alle Farben auf einmal"),
        SAISONFUNKEN(Category.TRAIL, "Saison-Funken", Material.GLOW_INK_SAC, -1, "Saison-Belohnung (Stufe 20)"),
        SAISONKRONE(Category.KILL, "Saison-Krone", Material.GOLDEN_HELMET, -1, "Saison-Belohnung (Stufe 10)"),

        GEIST(Category.DEATH, "Geist", Material.PHANTOM_MEMBRANE, 1500, "Ein Geist steigt auf, wenn du fällst"),
        ROSEN(Category.DEATH, "Rosenblätter", Material.POPPY, 2000, "Rote Blätter regnen herab"),
        BLITZSCHLAG(Category.DEATH, "Donnerschlag", Material.LIGHTNING_ROD, 3500, "Ein Blitz schlägt neben dir ein"),
        SCHWARZLOCH(Category.DEATH, "Schwarzes Loch", Material.ENDER_PEARL, 5000, "Alles wird in einen Wirbel gesogen"),

        KUERBIS(Category.HAT, "Kürbis", Material.CARVED_PUMPKIN, 1000, "Für deine Leiche"),
        KRONE(Category.HAT, "Goldkrone", Material.GOLDEN_HELMET, 3000, "Würdevoll gestorben"),
        PANZER(Category.HAT, "Schildkrötenhelm", Material.TURTLE_HELMET, 2000, "Hat leider nicht geholfen"),
        DRACHE(Category.HAT, "Drachenkopf", Material.DRAGON_HEAD, 6000, "Furchteinflößend – auch tot"),

        GOLD(Category.SKIN, "Goldene Waffen", Material.GOLD_INGOT, 6000, "Alle 3D-Waffen in Gold"),
        NEON(Category.SKIN, "Neon-Waffen", Material.GLOW_BERRIES, 7000, "Schwarz mit leuchtenden Akzenten"),
        TARN(Category.SKIN, "Tarn-Waffen", Material.MOSS_BLOCK, 4000, "Militär-Look"),
        SAISON(Category.SKIN, "Saison-Neon", Material.AMETHYST_SHARD, -1, "Saison-Belohnung (Stufe 30) – Neon-Waffen");

        public final Category cat;
        public final String name;
        public final Material icon;
        public final int defaultPrice;
        public final String desc;

        Cosmetic(Category c, String n, Material i, int p, String d) {
            cat = c;
            name = n;
            icon = i;
            defaultPrice = p;
            desc = d;
        }

        public String id() {
            return name().toLowerCase();
        }

        public static Cosmetic of(String id) {
            if (id == null) return null;
            for (Cosmetic c : values()) if (c.id().equalsIgnoreCase(id)) return c;
            return null;
        }
    }

    private final ZombiesPlugin plugin;
    private final File file;
    private YamlConfiguration yaml;
    private final Map<UUID, Map<Category, Cosmetic>> selected = new HashMap<>();

    public Cosmetics(ZombiesPlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "cosmetics.yml");
        yaml = YamlConfiguration.loadConfiguration(file);
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean("cosmetics.enabled", true);
    }

    public int price(Cosmetic c) {
        return plugin.getConfig().getInt("cosmetics.prices." + c.id(), c.defaultPrice);
    }

    public boolean owns(Player p, Cosmetic c) {
        if (p.hasPermission("zombies.cosmetics.all")) return true;
        return yaml.getStringList(p.getUniqueId() + ".owned").contains(c.id());
    }

    /** Kosmetik freischalten (z. B. Saison-Belohnung). @return true = neu */
    public boolean grant(UUID id, Cosmetic c) {
        List<String> owned = new ArrayList<>(yaml.getStringList(id + ".owned"));
        if (owned.contains(c.id())) return false;
        owned.add(c.id());
        yaml.set(id + ".owned", owned);
        save();
        return true;
    }

    /** Waffen-Skin-Suffix für die Modelle (gold/neon/tarn) oder null. */
    public String weaponSkin(Player p) {
        if (!enabled()) return null;
        Cosmetic c = selected(p, Category.SKIN);
        if (c == null) return null;
        return c == Cosmetic.SAISON ? "neon" : c.id();
    }

    /** Hut für die Leiche. */
    public org.bukkit.inventory.ItemStack hat(Player p) {
        if (!enabled()) return null;
        Cosmetic c = selected(p, Category.HAT);
        return c == null ? null : new org.bukkit.inventory.ItemStack(c.icon);
    }

    /** Effekt, wenn man zu Boden geht. */
    public void deathEffect(Player p, Location l) {
        if (!enabled()) return;
        Cosmetic c = selected(p, Category.DEATH);
        if (c == null) return;
        World w = l.getWorld();
        switch (c) {
            case GEIST -> {
                w.spawnParticle(Particle.SOUL, l.clone().add(0, 0.5, 0), 20, 0.3, 0.8, 0.3, 0.05);
                w.spawnParticle(Particle.SCULK_SOUL, l.clone().add(0, 1.5, 0), 6, 0.2, 0.4, 0.2, 0.05);
                w.playSound(l, Sound.ENTITY_VEX_AMBIENT, 1f, 0.6f);
            }
            case ROSEN -> {
                for (int i = 0; i < 25; i++)
                    w.spawnParticle(Particle.DUST, l.clone().add(ThreadLocalRandom.current().nextDouble(-1, 1), ThreadLocalRandom.current().nextDouble(0.5, 2.5),
                            ThreadLocalRandom.current().nextDouble(-1, 1)), 1, 0, 0, 0, new Particle.DustOptions(Color.fromRGB(200, 20, 40), 1.3f));
            }
            case BLITZSCHLAG -> w.strikeLightningEffect(l.clone().add(1.5, 0, 0));
            case SCHWARZLOCH -> {
                w.spawnParticle(Particle.PORTAL, l.clone().add(0, 1, 0), 80, 0.2, 0.2, 0.2, 1.5);
                w.spawnParticle(Particle.REVERSE_PORTAL, l.clone().add(0, 1, 0), 40, 1.2, 0.6, 1.2, 0.05);
                w.playSound(l, Sound.BLOCK_PORTAL_TRIGGER, 0.4f, 1.6f);
            }
            default -> {
            }
        }
    }

    public Cosmetic selected(Player p, Category cat) {
        Map<Category, Cosmetic> m = selected.get(p.getUniqueId());
        if (m != null && m.containsKey(cat)) return m.get(cat);
        Cosmetic c = Cosmetic.of(yaml.getString(p.getUniqueId() + "." + cat.name().toLowerCase()));
        if (c != null && !owns(p, c)) c = null;
        selected.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).put(cat, c);
        return c;
    }

    public void select(Player p, Category cat, Cosmetic c) {
        yaml.set(p.getUniqueId() + "." + cat.name().toLowerCase(), c == null ? null : c.id());
        selected.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).put(cat, c);
        save();
    }

    /** Kauf mit LobbySystem-Coins – zweimal klicken bestätigt. */
    public void buy(Player p, Cosmetic c, Runnable after) {
        if (owns(p, c)) {
            select(p, c.cat, selected(p, c.cat) == c ? null : c);
            after.run();
            return;
        }
        int price = price(c);
        if (c.defaultPrice < 0) {
            Msg.send(p, "<mut>" + c.name + " gibt es nur als Saison-Belohnung <dim>(/saison)");
            return;
        }
        if (!plugin.lobbyBridge().enabled()) {
            Msg.send(p, "<bad>Kosmetik braucht die LobbySystem-Datenbank (Coins).");
            return;
        }
        Pending pend = pending.get(p.getUniqueId());
        if (pend == null || pend.c != c || System.currentTimeMillis() - pend.at > 6000) {
            pending.put(p.getUniqueId(), new Pending(c, System.currentTimeMillis()));
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.4f);
            Msg.send(p, "<mut>Nochmal klicken, um <txt>" + c.name + "</txt> für <acc>" + Msg.num(price) + " Coins</acc> zu kaufen.");
            return;
        }
        pending.remove(p.getUniqueId());
        plugin.lobbyBridge().spend(p.getUniqueId(), price).thenAccept(ok -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            if (!ok) {
                p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1f);
                Msg.send(p, "<bad>Nicht genug Coins für " + c.name + " <dim>(" + Msg.num(price) + ")");
                return;
            }
            List<String> owned = new ArrayList<>(yaml.getStringList(p.getUniqueId() + ".owned"));
            owned.add(c.id());
            yaml.set(p.getUniqueId() + ".owned", owned);
            select(p, c.cat, c);
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.4f);
            Msg.send(p, "<ok>Gekauft & ausgewählt: <txt>" + c.name + " <dim>(-" + Msg.num(price) + " Coins)");
            after.run();
        }));
    }

    private record Pending(Cosmetic c, long at) {
    }

    private final Map<UUID, Pending> pending = new HashMap<>();

    public void forget(UUID id) {
        selected.remove(id);
        pending.remove(id);
    }

    private void save() {
        String data = yaml.saveToString();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                java.nio.file.Files.writeString(file.toPath(), data);
            } catch (IOException ex) {
                plugin.getLogger().warning("cosmetics.yml: " + ex.getMessage());
            }
        });
    }

    // ── Effekte ──────────────────────────────────────────────────────

    public void killEffect(Player killer, Location l) {
        if (killer == null || !enabled()) return;
        Cosmetic c = selected(killer, Category.KILL);
        if (c == null) return;
        World w = l.getWorld();
        Location m = l.clone().add(0, 1.0, 0);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        switch (c) {
            case HERZEN -> w.spawnParticle(Particle.HEART, m, 5, 0.4, 0.4, 0.4, 0);
            case NOTEN -> {
                for (int i = 0; i < 6; i++) w.spawnParticle(Particle.NOTE, m.clone().add(r.nextDouble(-0.5, 0.5), r.nextDouble(0, 0.8), r.nextDouble(-0.5, 0.5)), 0, r.nextDouble(), 0, 0, 1);
                w.playSound(m, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.5f, 0.8f + r.nextFloat());
            }
            case TINTE -> w.spawnParticle(Particle.SQUID_INK, m, 15, 0.3, 0.4, 0.3, 0.05);
            case SEELEN -> {
                w.spawnParticle(Particle.SOUL, m, 10, 0.3, 0.5, 0.3, 0.03);
                w.playSound(m, Sound.PARTICLE_SOUL_ESCAPE, 1f, 1f);
            }
            case KONFETTI -> {
                for (int i = 0; i < 24; i++) {
                    Color col = Color.fromRGB(java.awt.Color.HSBtoRGB(r.nextFloat(), 0.8f, 1f) & 0xFFFFFF);
                    w.spawnParticle(Particle.DUST, m.clone().add(r.nextDouble(-0.6, 0.6), r.nextDouble(-0.3, 0.9), r.nextDouble(-0.6, 0.6)), 1, 0, 0, 0, new Particle.DustOptions(col, 1f));
                }
            }
            case BLITZ -> {
                w.spawnParticle(Particle.ELECTRIC_SPARK, m, 30, 0.3, 0.6, 0.3, 0.2);
                w.playSound(m, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.25f, 1.8f);
            }
            case SAISONKRONE -> {
                w.spawnParticle(Particle.WAX_OFF, m.add(0, 0.6, 0), 20, 0.3, 0.3, 0.3, 0.5);
                w.spawnParticle(Particle.TOTEM_OF_UNDYING, m, 12, 0.2, 0.3, 0.2, 0.2);
                w.playSound(m, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.5f);
            }
            case FEUERWERK -> {
                w.spawnParticle(Particle.FIREWORK, m.add(0, 0.5, 0), 25, 0.1, 0.1, 0.1, 0.15);
                w.playSound(m, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.6f, 1.2f);
            }
            default -> {
            }
        }
    }

    /** Schuss-Spur zeichnen. @return false = Standard-Spur verwenden */
    public boolean trail(Player p, World w, Location eye, Vector dir, double len) {
        if (!enabled()) return false;
        Cosmetic c = selected(p, Category.TRAIL);
        if (c == null) return false;
        int i = 0;
        for (double d = 1.2; d < len; d += 0.9, i++) {
            Location at = eye.clone().add(dir.clone().multiply(d));
            switch (c) {
                case SCHNEE -> w.spawnParticle(Particle.SNOWFLAKE, at, 1, 0, 0, 0, 0);
                case FLAMME -> w.spawnParticle(Particle.FLAME, at, 1, 0, 0, 0, 0);
                case ENDSTAB -> w.spawnParticle(Particle.END_ROD, at, 1, 0, 0, 0, 0);
                case SEELENFEUER -> w.spawnParticle(Particle.SOUL_FIRE_FLAME, at, 1, 0, 0, 0, 0);
                case HERZSPUR -> {
                    if (i % 3 == 0) w.spawnParticle(Particle.HEART, at, 1, 0, 0, 0, 0);
                }
                case SAISONFUNKEN -> {
                    w.spawnParticle(Particle.WAX_ON, at, 1, 0, 0, 0, 0);
                    if (i % 2 == 0) w.spawnParticle(Particle.GLOW, at, 1, 0, 0, 0, 0);
                }
                case REGENBOGEN -> {
                    Color col = Color.fromRGB(java.awt.Color.HSBtoRGB((float) (d / 12.0), 0.85f, 1f) & 0xFFFFFF);
                    w.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, new Particle.DustOptions(col, 0.8f));
                }
                default -> {
                    return false;
                }
            }
        }
        return true;
    }
}
