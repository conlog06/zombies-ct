package de.crafterteam.zombies.content;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Ein Gegner-Typ aus mobs.yml – eigener Name, eigene Textur (Equipment-Asset im Pack), Fähigkeiten. */
public final class MobType {

    public final String id, name, texture;
    public final EntityType entity;
    public final double health, healthPerRound, damage, speed, scale;
    public final boolean boss, baby, headOnly;
    public final int size;
    public final Material weapon;
    public final List<Ability> abilities = new ArrayList<>();

    /** Fähigkeit: Name + Parameter ("laser:60:4" → laser, [60, 4]). */
    public record Ability(String type, String[] args) {
        public double num(int i, double def) {
            try {
                return i < args.length ? Double.parseDouble(args[i]) : def;
            } catch (NumberFormatException e) {
                return def;
            }
        }

        public String str(int i, String def) {
            return i < args.length ? args[i] : def;
        }
    }

    public MobType(String id, ConfigurationSection c) {
        this.id = id;
        name = c.getString("name", id);
        EntityType t;
        try {
            t = EntityType.valueOf(c.getString("entity", "ZOMBIE").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            t = EntityType.ZOMBIE;
        }
        entity = t;
        texture = c.getString("texture", "");
        health = c.getDouble("health", 20);
        healthPerRound = c.getDouble("health-per-round", 0);
        damage = c.getDouble("damage", 3);
        speed = c.getDouble("speed", 0.23);
        scale = c.getDouble("scale", 1.0);
        boss = c.getBoolean("boss", false);
        baby = c.getBoolean("baby", false);
        headOnly = c.getBoolean("head-only", false);
        size = c.getInt("size", 1);
        Material w = Material.matchMaterial(c.getString("weapon", "AIR"));
        weapon = w == null ? Material.AIR : w;
        for (String a : c.getStringList("abilities")) {
            String[] p = a.split(":");
            String[] args = new String[p.length - 1];
            System.arraycopy(p, 1, args, 0, args.length);
            abilities.add(new Ability(p[0].toLowerCase(Locale.ROOT), args));
        }
    }

    public Ability ability(String type) {
        for (Ability a : abilities) if (a.type.equals(type)) return a;
        return null;
    }

    public boolean has(String type) {
        return ability(type) != null;
    }

    public boolean fireImmune() {
        return has("fire-immune");
    }

    public double health(int round, double mult) {
        return Math.max(1, (health + healthPerRound * Math.max(0, round - 1)) * mult);
    }
}
