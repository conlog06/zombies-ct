package de.crafterteam.zombies.util;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldCreator;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Welt-Ordner für Paper 26.x: Welten liegen als Dimensionen unter &lt;level-name&gt;/dimensions/minecraft/&lt;name&gt;.
 * Ein klassischer Spielstand (mit level.dat) im Server-Ordner wird von Paper beim Laden automatisch dorthin migriert.
 */
public final class Worlds {

    private Worlds() {
    }

    public static String key(String name) {
        return name.toLowerCase(Locale.ROOT).replace(' ', '_');
    }

    /** Hauptwelt-Ordner (enthält dimensions/). */
    public static File levelRoot() {
        for (World w : Bukkit.getWorlds()) {
            for (File p = w.getWorldFolder(); p != null; p = p.getParentFile()) {
                if (p.getName().equals("dimensions") && p.getParentFile() != null) return p.getParentFile();
            }
        }
        return new File(Bukkit.getWorldContainer(), "world");
    }

    public static File dimensionsDir() {
        return new File(levelRoot(), "dimensions/minecraft");
    }

    public static World find(String name) {
        if (name == null) return null;
        World w = Bukkit.getWorld(name);
        if (w != null) return w;
        for (World x : Bukkit.getWorlds()) {
            if (x.getName().equalsIgnoreCase(name) || x.getKey().getKey().equalsIgnoreCase(key(name))) return x;
        }
        return null;
    }

    private static boolean isSave(File f) {
        return f.isDirectory() && (new File(f, "level.dat").isFile() || new File(f, "region").isDirectory());
    }

    /** Gibt es die Welt (geladen, klassischer Ordner im Server-Ordner oder schon migrierte Dimension)? */
    public static boolean exists(String name) {
        return find(name) != null || isSave(new File(Bukkit.getWorldContainer(), name))
                || new File(dimensionsDir(), key(name)).isDirectory();
    }

    private static void deleteTree(java.nio.file.Path root) throws IOException {
        if (!java.nio.file.Files.exists(root)) return;
        try (var walk = java.nio.file.Files.walk(root)) {
            for (java.nio.file.Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) java.nio.file.Files.delete(p);
        }
    }

    /**
     * Welt für eine weitere Partie kopieren (gleiche Map, eigene Welt). Die Quelle wird vorher gespeichert.
     * @return die geladene Kopie oder null
     */
    public static World copy(World source, String name) throws IOException {
        World have = find(name);
        if (have != null) return have;
        File src = source.getWorldFolder();
        File dest = new File(src.getParentFile(), key(name));
        if (src.getParentFile().equals(Bukkit.getWorldContainer())) dest = new File(Bukkit.getWorldContainer(), name);
        if (!dest.isDirectory()) {
            source.save(true);   // wartet, bis alle Chunks auf der Platte sind
            // erst in einen Zwischenordner – eine abgebrochene Kopie gilt sonst beim nächsten Start als fertig
            java.nio.file.Path from = src.toPath(), to = dest.toPath().resolveSibling(dest.getName() + "_tmp");
            deleteTree(to);
            try (var walk = java.nio.file.Files.walk(from)) {
                for (java.nio.file.Path pth : (Iterable<java.nio.file.Path>) walk::iterator) {
                    String n = pth.getFileName().toString();
                    if (n.equals("uid.dat") || n.equals("session.lock")) continue;
                    java.nio.file.Path t = to.resolve(from.relativize(pth));
                    if (java.nio.file.Files.isDirectory(pth)) java.nio.file.Files.createDirectories(t);
                    else java.nio.file.Files.copy(pth, t, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
            java.nio.file.Files.move(to, dest.toPath());
        }
        return load(name);
    }

    public static World load(String name) {
        World w = find(name);
        if (w != null) return w;
        w = new WorldCreator(name).createWorld();
        if (w != null) w.setAutoSave(true);
        return w;
    }

    /**
     * Alten Spielstand an den richtigen Platz holen: liegt er im Server-Ordner oder (falsch) unter
     * world/dimensions/minecraft/ unter einem der gegebenen Namen, wird er als &lt;target&gt; in den Server-Ordner verschoben.
     *
     * @return Beschreibung, was passiert ist (null = nichts gefunden)
     */
    public static String rescue(String target, String... names) throws IOException {
        File dest = new File(Bukkit.getWorldContainer(), target);
        if (isSave(dest)) return "";
        File[] places = {Bukkit.getWorldContainer(), dimensionsDir()};
        for (File place : places) {
            File[] list = place.listFiles(File::isDirectory);
            if (list == null) continue;
            for (File f : list) {
                if (!new File(f, "level.dat").isFile()) continue;     // nur komplette (alte) Spielstände
                boolean match = f.getName().equalsIgnoreCase(target);
                for (String n : names) match |= f.getName().equalsIgnoreCase(n);
                if (!match || f.equals(levelRoot())) continue;
                Path from = f.toPath(), to = dest.toPath();
                Files.move(from, to);
                // Sperrdatei der alten Sitzung entfernen
                Files.deleteIfExists(to.resolve("session.lock"));
                return place.equals(Bukkit.getWorldContainer())
                        ? "Ordner " + f.getName() + " → " + target + " umbenannt"
                        : "Ordner aus " + place.getName() + "/" + f.getName() + " nach " + target + " (Server-Ordner) verschoben";
            }
        }
        return null;
    }
}
