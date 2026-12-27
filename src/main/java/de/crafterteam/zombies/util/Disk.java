package de.crafterteam.zombies.util;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Dateien sicher schreiben: im Hintergrund, in der richtigen Reihenfolge (ein älterer Stand überschreibt nie einen neueren)
 * und über eine Zwischendatei, damit ein Absturz keine halbe Datei hinterlässt. Beim Herunterfahren direkt.
 */
public final class Disk {

    private static final AtomicLong SEQ = new AtomicLong();
    private static final Map<String, Long> LATEST = new ConcurrentHashMap<>();

    private Disk() {
    }

    public static void save(Plugin plugin, File file, String data) {
        String key = file.getAbsolutePath();
        long version = SEQ.incrementAndGet();
        LATEST.put(key, version);
        Runnable write = () -> {
            synchronized (Disk.class) {
                if (LATEST.getOrDefault(key, 0L) != version) return;
                Path target = file.toPath(), tmp = target.resolveSibling(file.getName() + ".tmp");
                try {
                    Files.createDirectories(target.toAbsolutePath().getParent());
                    Files.writeString(tmp, data);
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ex) {
                    plugin.getLogger().warning(file.getName() + " konnte nicht gespeichert werden: " + ex.getMessage());
                }
            }
        };
        // beim Herunterfahren nimmt der Scheduler keine Aufgaben mehr an
        if (plugin.isEnabled()) Bukkit.getScheduler().runTaskAsynchronously(plugin, write);
        else write.run();
    }
}
