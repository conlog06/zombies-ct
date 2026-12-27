package de.crafterteam.zombies.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.util.Vector;

import java.util.Locale;

/** Positionen als Text ("x,y,z[,yaw,pitch]") – Welt kommt von der Map. */
public final class Loc {

    private static final java.util.Map<String, double[]> PARSED = new java.util.concurrent.ConcurrentHashMap<>();

    private Loc() {
    }

    public static String str(Location l) {
        return String.format(Locale.ROOT, "%.2f,%.2f,%.2f,%.1f,%.1f", l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
    }

    public static String block(Block b) {
        return b.getX() + "," + b.getY() + "," + b.getZ();
    }

    public static String vec(Vector v) {
        return v.getBlockX() + "," + v.getBlockY() + "," + v.getBlockZ();
    }

    public static Location parse(World w, String s) {
        if (s == null || s.isBlank()) return null;
        // Map-Positionen werden mehrmals pro Sekunde gebraucht → Zahlen nur einmal aus dem Text lesen
        double[] v = PARSED.get(s);
        if (v == null) {
            String[] p = s.split(",");
            v = p.length >= 5 ? new double[]{d(p[0]), d(p[1]), d(p[2]), d(p[3]), d(p[4])} : new double[]{d(p[0]), d(p[1]), d(p[2]), 0, 0};
            if (PARSED.size() > 5000) PARSED.clear();
            PARSED.put(s, v);
        }
        return new Location(w, v[0], v[1], v[2], (float) v[3], (float) v[4]);
    }

    public static Vector parseVec(String s) {
        String[] p = s.split(",");
        return new Vector(Math.floor(d(p[0])), Math.floor(d(p[1])), Math.floor(d(p[2])));
    }

    private static double d(String s) {
        return Double.parseDouble(s.trim());
    }

    public static World world(String name) {
        return name == null ? null : Bukkit.getWorld(name);
    }

    public static Location center(World w, Vector min, Vector max) {
        return new Location(w, (min.getX() + max.getX() + 1) / 2.0, (min.getY() + max.getY() + 1) / 2.0, (min.getZ() + max.getZ() + 1) / 2.0);
    }
}
