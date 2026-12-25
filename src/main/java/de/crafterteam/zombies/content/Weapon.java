package de.crafterteam.zombies.content;

import org.bukkit.Material;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Waffen-Definitionen. Werte pro Stufe: Stufe 0 = normal, ab Stufe 1 = "Ultimativ" (Ultimate-Maschine).
 * Zeiten in Ticks (20 = 1 s).
 */
public record Weapon(String id, String name, Material material, Special special,
                     double damage, int clip, int ammo, int fireDelay, int reload,
                     int gold, int pellets, double spread, double range, int pierce, int maxLevel) {

    public enum Special {
        NONE, MELEE, ROCKET, FLAME, ZAP, FROST, POISON, SOAK, GOLD, PUNCH
    }

    private static final Map<String, Weapon> ALL = new LinkedHashMap<>();

    static {
        reg(new Weapon("messer", "Kampfmesser", Material.IRON_SWORD, Special.MELEE, 6, 0, 0, 10, 0, 10, 1, 0, 3, 1, 1));
        // Nahkampf-Upgrades (Team-Maschine)
        reg(new Weapon("machete", "Machete", Material.IRON_SWORD, Special.MELEE, 11, 0, 0, 10, 0, 10, 1, 0, 3.3, 2, 1));
        reg(new Weapon("kettensaege", "Kettensäge", Material.NETHERITE_AXE, Special.MELEE, 15, 0, 0, 5, 0, 10, 1, 0, 3.5, 3, 1));
        reg(new Weapon("pistole", "Pistole", Material.WOODEN_HOE, Special.NONE, 6, 10, 300, 10, 30, 10, 1, 0, 40, 1, 1));
        reg(new Weapon("sturmgewehr", "Sturmgewehr", Material.STONE_HOE, Special.NONE, 6, 32, 288, 4, 30, 7, 1, 0.02, 45, 1, 1));
        reg(new Weapon("schrotflinte", "Schrotflinte", Material.IRON_HOE, Special.NONE, 4.5, 5, 65, 28, 30, 8, 10, 0.11, 16, 1, 1));
        reg(new Weapon("praezisionsgewehr", "Präzisionsgewehr", Material.WOODEN_SHOVEL, Special.NONE, 20, 4, 40, 30, 40, 30, 1, 0, 90, 2, 1));
        reg(new Weapon("raketenwerfer", "Raketenwerfer", Material.STONE_SHOVEL, Special.ROCKET, 15, 4, 20, 40, 60, 20, 1, 0, 50, 1, 1));
        reg(new Weapon("flammenwerfer", "Flammenwerfer", Material.GOLDEN_HOE, Special.FLAME, 2, 50, 350, 2, 60, 4, 1, 0, 7, 99, 1));
        reg(new Weapon("blitzschleuder", "Blitzschleuder", Material.DIAMOND_PICKAXE, Special.ZAP, 12, 10, 100, 10, 40, 15, 1, 0, 35, 1, 1));
        reg(new Weapon("frostkanone", "Frostkanone", Material.SHEARS, Special.FROST, 15, 4, 60, 18, 40, 20, 1, 0, 40, 99, 1));
        reg(new Weapon("giftpfeilrohr", "Giftpfeil-Rohr", Material.IRON_SHOVEL, Special.POISON, 10, 10, 100, 10, 60, 20, 1, 0, 40, 1, 1));
        reg(new Weapon("wasserwerfer", "Wasserwerfer", Material.DIAMOND_HOE, Special.SOAK, 5, 32, 256, 4, 30, 5, 1, 0.02, 25, 1, 1));
        reg(new Weapon("goldgraeber", "Goldgräber", Material.GOLDEN_PICKAXE, Special.GOLD, 6, 7, 70, 10, 30, 10, 1, 0, 40, 1, 5));
        reg(new Weapon("schockfaust", "Schockfaust", Material.DIAMOND_AXE, Special.PUNCH, 6, 0, 0, 10, 0, 10, 1, 0, 4, 3, 1));
        // Wunderwaffe – nur sehr selten aus der Glückskiste: durchschlägt alles in einer Linie
        reg(new Weapon("strahlenkanone", "Strahlenkanone", Material.NETHERITE_HOE, Special.NONE, 28, 20, 160, 6, 40, 12, 1, 0, 60, 99, 1));
    }

    private static void reg(Weapon w) {
        ALL.put(w.id, w);
    }

    public static Weapon get(String id) {
        return id == null ? null : ALL.get(id.toLowerCase());
    }

    public static Collection<Weapon> all() {
        return ALL.values();
    }

    public boolean usesAmmo() {
        return clip > 0;
    }

    // ── Werte je Stufe ──────────────────────────────────────────────

    public double damage(int level) {
        if (id.equals("goldgraeber")) return switch (Math.min(level, 5)) {
            case 0 -> 6; case 1 -> 8; case 2 -> 10; case 3 -> 12; case 4 -> 15; default -> 20;
        };
        return level <= 0 ? damage : damage * 1.35;
    }

    public int clip(int level) {
        if (level <= 0) return clip;
        if (id.equals("goldgraeber")) return clip + 3 * level;
        return (int) Math.ceil(clip * 1.25);
    }

    public int ammo(int level) {
        if (level <= 0) return ammo;
        if (id.equals("goldgraeber")) return ammo + 30 * level;
        return (int) Math.ceil(ammo * 1.4);
    }

    public int reload(int level) {
        return level <= 0 ? reload : Math.max(10, (int) (reload * 0.65));
    }

    public int fireDelay(int level) {
        return level <= 0 ? fireDelay : Math.max(2, (int) Math.round(fireDelay * 0.85));
    }

    public int pierce(int level) {
        return level <= 0 ? pierce : pierce + (pierce >= 99 ? 0 : 1);
    }

    public String model(int level) {
        return level <= 0 ? id : id + "_ult";
    }

    public String displayName(int level) {
        if (level <= 0) return name;
        return "Ultimative " + name + (maxLevel > 1 ? " " + roman(level) : "");
    }

    private static String roman(int n) {
        return switch (n) {
            case 1 -> "I"; case 2 -> "II"; case 3 -> "III"; case 4 -> "IV"; case 5 -> "V"; default -> String.valueOf(n);
        };
    }
}
