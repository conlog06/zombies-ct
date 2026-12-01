package de.crafterteam.zombies.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.util.Vector;

import java.util.Locale;

/** Positionen als Text ("x,y,z[,yaw,pitch]") – Welt kommt von der Map. */
public final class Loc {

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
        String[] p = s.split(",");
        Location l = new Location(w, d(p[0]), d(p[1]), d(p[2]));
        if (p.length >= 5) {
            l.setYaw((float) d(p[3]));
            l.setPitch((float) d(p[4]));
        }
        return l;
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
