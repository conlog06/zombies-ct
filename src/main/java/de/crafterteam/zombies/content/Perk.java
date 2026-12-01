package de.crafterteam.zombies.content;

/** Perks aus den Perk-Automaten. Gehen beim Tod (nicht beim Am-Boden-Liegen) verloren. */
public enum Perk {
    SCHNELLBELEBUNG("Schnellbelebung", "Belebe Mitspieler viel schneller", "#F59E0B"),
    SCHNELLFEUER("Schnellfeuer", "+25 % Feuerrate für alle Waffen", "#EF4444"),
    EXTRAWAFFE("Extrawaffe", "Ein dritter Waffenplatz", "#A1A1AA"),
    TEMPO("Tempo", "Dauerhaft Schnelligkeit I", "#38BDF8"),
    FROSTMUNITION("Frostmunition", "Treffer verlangsamen Gegner", "#93C5FD"),
    FLAMMENMUNITION("Flammenmunition", "Treffer setzen Gegner in Brand", "#FB923C"),
    ZAEHEIT("Zähigkeit", "+5 Herzen maximale Gesundheit", "#FACC15");

    public final String display, description, color;

    Perk(String display, String description, String color) {
        this.display = display;
        this.description = description;
        this.color = color;
    }

    public String icon() {
        return "perk_" + name().toLowerCase();
    }

    public static Perk of(String s) {
        if (s == null) return null;
        for (Perk p : values()) if (p.name().equalsIgnoreCase(s) || p.display.equalsIgnoreCase(s)) return p;
        return null;
    }
}
