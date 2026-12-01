package de.crafterteam.zombies.game;

import de.crafterteam.zombies.ZombiesPlugin;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Lebendige Spielwelt: Umgebungsgeräusche aus der Ferne (Stöhnen, Glas, Kratzen, Sirenen), Asche & Staub in der Luft,
 * Tropfen, Gewitter bei Boss-Runden, Lichtflackern ohne Strom und ein Herzschlag bei wenig Leben.
 * Alles nur für Spieler der Partie und sparsam (einmal pro Sekunde).
 */
public final class Atmosphere {

    private record Ambient(Sound sound, float volume, float minPitch, float maxPitch, double distance) {
    }

    private static final List<Ambient> SOUNDS = List.of(
            new Ambient(Sound.ENTITY_ZOMBIE_AMBIENT, 0.6f, 0.5f, 0.8f, 14),
            new Ambient(Sound.ENTITY_ZOMBIE_ATTACK_WOODEN_DOOR, 0.35f, 0.6f, 0.9f, 18),
            new Ambient(Sound.BLOCK_GLASS_BREAK, 0.4f, 0.5f, 0.8f, 20),
            new Ambient(Sound.AMBIENT_CAVE, 0.6f, 0.8f, 1.2f, 0),
            new Ambient(Sound.BLOCK_CHAIN_STEP, 0.5f, 0.5f, 0.7f, 10),
            new Ambient(Sound.ENTITY_ZOMBIE_VILLAGER_AMBIENT, 0.45f, 0.5f, 0.7f, 16),
            new Ambient(Sound.BLOCK_IRON_DOOR_CLOSE, 0.4f, 0.5f, 0.7f, 18),
            new Ambient(Sound.ENTITY_WITHER_AMBIENT, 0.12f, 0.5f, 0.6f, 24),
            new Ambient(Sound.BLOCK_FIRE_AMBIENT, 0.6f, 0.8f, 1.1f, 6));

    private final ZombiesPlugin plugin;
    private final Game game;
    private int counter;

    public Atmosphere(ZombiesPlugin plugin, Game game) {
        this.plugin = plugin;
        this.game = game;
    }

    /** Einmal pro Sekunde. */
    public void tick(boolean running, boolean bossAlive) {
        if (!plugin.getConfig().getBoolean("atmosphere.enabled", true)) return;
        counter++;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        World w = game.world();
        if (w == null) return;
        // Gewitter in Boss-Runden
        if (running && plugin.getConfig().getBoolean("atmosphere.boss-storm", true)) {
            if (bossAlive && !w.hasStorm()) {
                w.setStorm(true);
                w.setThundering(true);
            } else if (!bossAlive && w.hasStorm()) {
                w.setStorm(false);
                w.setThundering(false);
            }
        }
        for (ZPlayer z : game.players()) {
            Player p = z.player();
            if (p == null || p.getWorld() != w) continue;
            Location l = p.getLocation();
            // Staub & Asche schweben durch die Räume
            p.spawnParticle(Particle.WHITE_ASH, l.clone().add(0, 1.5, 0), 12, 6, 2.5, 6, 0.0);
            if (r.nextInt(3) == 0) p.spawnParticle(Particle.ASH, l.clone().add(0, 2, 0), 8, 5, 2, 5, 0.0);
            // Wassertropfen von der Decke
            if (r.nextInt(4) == 0) p.spawnParticle(Particle.DRIPPING_WATER, l.clone().add(r.nextDouble(-4, 4), 3, r.nextDouble(-4, 4)), 1);
            // ferne Geräusche
            if (r.nextInt(100) < plugin.getConfig().getInt("atmosphere.sound-chance", 9)) {
                Ambient a = SOUNDS.get(r.nextInt(SOUNDS.size()));
                Location at = a.distance <= 0 ? l : l.clone().add(r.nextDouble(-1, 1) * a.distance, r.nextDouble(-2, 3), r.nextDouble(-1, 1) * a.distance);
                p.playSound(at, a.sound, a.volume, (float) r.nextDouble(a.minPitch, a.maxPitch));
            }
            if (!running) continue;
            // Lichtflackern ohne Strom (kurzer Dunkelheits-Puls)
            if (!game.power() && game.round() >= 3 && r.nextInt(240) == 0 && plugin.getConfig().getBoolean("atmosphere.flicker", true)) {
                p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS, 40, 0, true, false, false));
                p.playSound(l, Sound.BLOCK_LEVER_CLICK, 0.6f, 0.5f);
            }
            // Herzschlag bei wenig Leben
            if (z.alive() && p.getHealth() <= 6 && counter % 2 == 0) p.playSound(l, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.8f, 0.6f);
        }
    }

    /** Sirene zum Rundenbeginn. */
    public void roundStart(int round) {
        if (!plugin.getConfig().getBoolean("atmosphere.enabled", true)) return;
        for (ZPlayer z : game.players()) {
            Player p = z.player();
            if (p == null) continue;
            for (int i = 0; i < 3; i++) {
                int d = i;
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    if (p.isOnline()) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, 0.5f, d % 2 == 0 ? 0.6f : 0.8f);
                }, i * 6L);
            }
        }
    }

    public void reset() {
        World w = game.world();
        if (w != null && w.hasStorm()) {
            w.setStorm(false);
            w.setThundering(false);
        }
    }
}
