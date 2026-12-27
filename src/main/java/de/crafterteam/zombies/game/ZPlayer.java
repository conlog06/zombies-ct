package de.crafterteam.zombies.game;

import de.crafterteam.zombies.content.Perk;
import de.crafterteam.zombies.content.Weapon;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/** Spielerzustand innerhalb einer Runde. Hotbar: 0 = Messer, 1–3 = Schusswaffen (3 nur mit Extrawaffe). */
public final class ZPlayer {

    public enum State { ALIVE, DOWNED, DEAD }

    public final UUID id;
    public final String name;
    public int shownGold = -1;
    public int gold, goldTotal, kills, downs, revives, deaths, headshots;
    public State state = State.ALIVE;
    public boolean recorded;
    public int combo, bestCombo, headshotKills;
    public double damage;
    /** Anti-AFK: letzte Aktivität (Tick) */
    public long lastActive;
    public boolean afkWarned;
    /** Zähler für Tagesaufgaben/Erfolge (pro Partie) */
    public int luckyOpened, doorsOpened, trapsUsed, upgrades;
    /** Granaten & Schutzengel */
    public int frag, molotov, decoy;
    public long lastThrow, lastQuick, lastDrop, safeUntil;
    public boolean totem, secret;
    public long lastKill;
    public final WeaponSlot[] slots = new WeaponSlot[4];
    public final Set<Perk> perks = EnumSet.noneOf(Perk.class);
    public int armorUpper, armorLower;      // 0 = keine, 1 Leder, 2 Gold, 3 Eisen, 4 Diamant
    // Am Boden
    public long downedUntil;
    public int reviveProgress;
    public UUID reviver;
    public TextDisplay downedLabel;
    /** Liegende Leiche (Mannequin) eines toten Spielers. */
    public org.bukkit.entity.Entity corpse;
    // Glückskiste
    public Weapon luckyWeapon;
    public long luckyUntil;

    public ZPlayer(Player p) {
        this.id = p.getUniqueId();
        this.name = p.getName();
        slots[0] = new WeaponSlot(Weapon.get("messer"), 0);
        slots[1] = new WeaponSlot(Weapon.get("pistole"), 0);
    }

    public Player player() {
        return Bukkit.getPlayer(id);
    }

    public boolean alive() {
        return state == State.ALIVE;
    }

    public int maxSlots() {
        return perks.contains(Perk.EXTRAWAFFE) ? 3 : 2;
    }

    public WeaponSlot slot(int hotbar) {
        return hotbar >= 0 && hotbar < slots.length ? slots[hotbar] : null;
    }

    public int find(Weapon w) {
        for (int i = 1; i < slots.length; i++) if (slots[i] != null && slots[i].weapon == w) return i;
        return -1;
    }

    public int freeSlot() {
        for (int i = 1; i <= maxSlots(); i++) if (slots[i] == null) return i;
        return -1;
    }

    public void addGold(int amount) {
        gold += amount;
        if (amount > 0) goldTotal += amount;
    }
}
