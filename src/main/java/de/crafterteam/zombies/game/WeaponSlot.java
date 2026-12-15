package de.crafterteam.zombies.game;

import de.crafterteam.zombies.content.Weapon;

/** Eine Waffe im Inventar eines Spielers – mit Magazin, Reserve und Ultimate-Stufe. */
public final class WeaponSlot {

    public final Weapon weapon;
    public int level, clip, ammo;
    /** Veredelung (Veredler-Maschine): feuer, frost, blitz, gift – null = keine. */
    public String element;
    public long nextShot, reloadEnd, reloadStart;

    public WeaponSlot(Weapon weapon, int level) {
        this.weapon = weapon;
        this.level = level;
        refill();
    }

    public void refill() {
        clip = weapon.clip(level);
        ammo = weapon.ammo(level) - clip;
    }

    public boolean reloading(long tick) {
        return reloadEnd > tick;
    }

    public boolean canUpgrade() {
        return level < weapon.maxLevel();
    }
}
