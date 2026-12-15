package de.crafterteam.zombies.map;

import de.crafterteam.zombies.util.Loc;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Baut eine spielfertige Demo-Map (4 Räume im 2×2-Raster, Türen, 8 Fenster mit Spawn-Nischen, alle Shops).
 * Gut zum Testen – oder als Rohbau, den man danach schöner gestaltet.
 */
public final class MapGenerator {

    private record Style(Material floor, Material floor2, Material wall, Material wall2, Material ceiling, Material light,
                         Material door, Material window, String[] rooms) {
    }

    private static Style style(String theme) {
        if ("blutvilla".equalsIgnoreCase(theme)) return new Style(Material.DARK_OAK_PLANKS, Material.SPRUCE_PLANKS,
                Material.DEEPSLATE_BRICKS, Material.CRACKED_DEEPSLATE_BRICKS, Material.DARK_OAK_PLANKS, Material.SHROOMLIGHT,
                Material.DARK_OAK_FENCE, Material.SPRUCE_FENCE, new String[]{"Vorhof", "Bibliothek", "Krypta", "Thronsaal"});
        return new Style(Material.GRAY_CONCRETE, Material.POLISHED_ANDESITE, Material.BRICKS, Material.STONE_BRICKS,
                Material.SMOOTH_STONE, Material.SEA_LANTERN, Material.IRON_BARS, Material.OAK_FENCE,
                new String[]{"Gasse", "Büro", "Galerie", "Kraftwerk"});
    }

    private final World w;
    private final int x0, y0, z0;
    private final Style st;
    private final Random rnd = new Random(42);

    public MapGenerator(Location at, String theme) {
        this.w = at.getWorld();
        this.x0 = at.getBlockX();
        this.y0 = at.getBlockY() - 1;
        this.z0 = at.getBlockZ();
        this.st = style(theme);
    }

    private void set(int x, int y, int z, Material m) {
        w.getBlockAt(x, y, z).setType(m, false);
    }

    private void set(int x, int y, int z, String data) {
        w.getBlockAt(x, y, z).setBlockData(Bukkit.createBlockData(data), false);
    }

    public ZMap build(String id, String theme) {
        // 1) Platz schaffen
        for (int x = x0 - 6; x <= x0 + 38; x++)
            for (int z = z0 - 6; z <= z0 + 38; z++)
                for (int y = y0; y <= y0 + 8; y++) set(x, y, z, Material.AIR);
        // 2) Boden, Decke, Wände
        for (int x = x0; x <= x0 + 32; x++)
            for (int z = z0; z <= z0 + 32; z++) {
                int rx = x - x0, rz = z - z0;
                set(x, y0, z, rnd.nextInt(5) == 0 ? st.floor2 : st.floor);
                boolean light = rx % 16 != 0 && rz % 16 != 0 && rx % 4 == 2 && rz % 4 == 2;
                set(x, y0 + 6, z, light ? st.light : st.ceiling);
                if (rx % 16 == 0 || rz % 16 == 0)
                    for (int y = y0 + 1; y <= y0 + 5; y++) set(x, y, z, rnd.nextInt(6) == 0 ? st.wall2 : st.wall);
            }
        ZMap m = new ZMap(id);
        m.theme = theme.toLowerCase();
        m.world = w.getName();
        m.display = Character.toUpperCase(id.charAt(0)) + id.substring(1);
        String[] ids = {"start", "raum2", "raum3", "raum4"};
        for (int i = 0; i < 4; i++) m.rooms.put(ids[i], new ZMap.Room(ids[i], st.rooms[i]));
        m.startRoom = "start";
        m.spawn = Loc.str(new Location(w, x0 + 8.5, y0 + 1, z0 + 8.5, -45, 0));
        // 3) Türen (zwischen den Räumen)
        door(m, "door1", x0 + 16, z0 + 7, true, "start", "raum2", 750);
        door(m, "door2", x0 + 7, z0 + 16, false, "start", "raum3", 750);
        door(m, "door3", x0 + 23, z0 + 16, false, "raum2", "raum4", 1000);
        door(m, "door4", x0 + 16, z0 + 23, true, "raum3", "raum4", 1000);
        // 4) Fenster (2 je Raum) mit Spawn-Nischen
        window(m, "start", x0, z0 + 7, -1, 0);
        window(m, "start", x0 + 7, z0, 0, -1);
        window(m, "raum2", x0 + 32, z0 + 7, 1, 0);
        window(m, "raum2", x0 + 23, z0, 0, -1);
        window(m, "raum3", x0, z0 + 23, -1, 0);
        window(m, "raum3", x0 + 7, z0 + 32, 0, 1);
        window(m, "raum4", x0 + 32, z0 + 23, 1, 0);
        window(m, "raum4", x0 + 23, z0 + 32, 0, 1);
        // 5) Shops
        int[][] c = {{3, 3}, {13, 3}, {3, 13}, {13, 13}};
        // Start
        shop(m, 0, c[0], ZMap.ShopType.ARMOR, "leather_upper", 50);
        shop(m, 0, c[1], ZMap.ShopType.ARMOR, "leather_lower", 75);
        shop(m, 0, c[2], ZMap.ShopType.WEAPON, "pistole", 200);
        shop(m, 0, c[3], ZMap.ShopType.PERK, "schnellbelebung", 500);
        // Raum 2
        shop(m, 1, c[0], ZMap.ShopType.WEAPON, "schrotflinte", 400);
        shop(m, 1, c[1], ZMap.ShopType.ARMOR, "gold_upper", 500);
        shop(m, 1, c[2], ZMap.ShopType.PERK, "tempo", 500);
        shop(m, 1, c[3], ZMap.ShopType.PERK, "extrawaffe", 1500);
        // Raum 3
        shop(m, 2, c[0], ZMap.ShopType.WEAPON, "sturmgewehr", 500);
        shop(m, 2, c[1], ZMap.ShopType.ARMOR, "iron_lower", 700);
        shop(m, 2, c[2], ZMap.ShopType.PERK, "schnellfeuer", 1000);
        shop(m, 2, c[3], ZMap.ShopType.WEAPON, "praezisionsgewehr", 1000);
        // Raum 4
        shop(m, 3, c[0], ZMap.ShopType.POWER, "", 0);
        shop(m, 3, c[1], ZMap.ShopType.ULTIMATE, "", 1500);
        shop(m, 3, c[2], ZMap.ShopType.LUCKY, "", 1000);
        shop(m, 3, c[3], ZMap.ShopType.TEAM, "", 0);
        shop(m, 3, new int[]{5, 8}, ZMap.ShopType.ARMOR, "iron_upper", 800);
        shop(m, 3, new int[]{11, 8}, ZMap.ShopType.WEAPON, "raketenwerfer", 1000);
        shop(m, 3, new int[]{8, 5}, ZMap.ShopType.PERK, "zaeheit", 1000);
        return m;
    }

    private void door(ZMap m, String id, int x, int z, boolean alongZ, String a, String b, int price) {
        ZMap.Door d = new ZMap.Door(id);
        d.price = price;
        d.roomA = a;
        d.roomB = b;
        for (int i = 0; i < 3; i++)
            for (int y = y0 + 1; y <= y0 + 3; y++) {
                int bx = alongZ ? x : x + i, bz = alongZ ? z + i : z;
                set(bx, y, bz, st.door);
                d.blocks.add(ZMap.SavedBlock.of(w.getBlockAt(bx, y, bz)));
            }
        d.min = new org.bukkit.util.Vector(x, y0 + 1, z);
        d.max = alongZ ? new org.bukkit.util.Vector(x, y0 + 3, z + 2) : new org.bukkit.util.Vector(x + 2, y0 + 3, z);
        m.doors.put(id, d);
    }

    /** Fenster in der Außenwand bei (x,z) (Startblock einer 3er-Reihe), Richtung (dx,dz) zeigt nach außen. */
    private void window(ZMap m, String room, int x, int z, int dx, int dz) {
        ZMap.Window win = new ZMap.Window(m.nextId(m.windows, "win"));
        win.room = room;
        boolean alongZ = dx != 0;   // Wand in x-Richtung → Fenster entlang z
        List<Block> blocks = new ArrayList<>();
        for (int i = 0; i < 3; i++)
            for (int y = y0 + 1; y <= y0 + 3; y++) {
                int bx = alongZ ? x : x + i, bz = alongZ ? z + i : z;
                set(bx, y, bz, st.window);
                blocks.add(w.getBlockAt(bx, y, bz));
            }
        blocks.sort(Comparator.comparingInt(Block::getY).reversed());
        for (Block b : blocks) win.blocks.add(ZMap.SavedBlock.of(b));
        // Nische draußen: 3 breit, 3 tief, 3 hoch, rundum geschlossen
        int cx = alongZ ? x : x + 1, cz = alongZ ? z + 1 : z;
        for (int depth = 1; depth <= 4; depth++)
            for (int lat = -2; lat <= 2; lat++)
                for (int y = y0; y <= y0 + 4; y++) {
                    int bx = cx + dx * depth + (alongZ ? 0 : lat);
                    int bz = cz + dz * depth + (alongZ ? lat : 0);
                    boolean shell = depth == 4 || Math.abs(lat) == 2 || y == y0 || y == y0 + 4;
                    set(bx, y, bz, shell ? (y == y0 ? st.floor2 : st.wall) : Material.AIR);
                }
        win.spawn = Loc.str(new Location(w, cx + dx * 3 + 0.5, y0 + 1, cz + dz * 3 + 0.5));
        win.inside = Loc.str(new Location(w, cx - dx * 2 + 0.5, y0 + 1, cz - dz * 2 + 0.5));
        m.windows.put(win.id, win);
    }

    private void shop(ZMap m, int room, int[] rel, ZMap.ShopType type, String arg, int price) {
        int ox = x0 + (room % 2) * 16, oz = z0 + (room / 2) * 16;
        int x = ox + rel[0], z = oz + rel[1], y = y0 + 1;
        ZMap.Shop s = new ZMap.Shop(m.nextId(m.shops, "shop"));
        s.type = type;
        s.arg = arg;
        s.price = price;
        switch (type) {
            case WEAPON -> set(x, y, z, Material.IRON_BLOCK);
            case ARMOR -> set(x, y, z, Material.CHISELED_STONE_BRICKS);
            case PERK -> set(x, y, z, Material.AMETHYST_BLOCK);
            case POWER -> {
                set(x, y, z, Material.POLISHED_BLACKSTONE);
                set(x, y + 1, z, "minecraft:lever[face=floor,facing=north,powered=false]");
                y = y + 1;
            }
            case ULTIMATE -> set(x, y, z, Material.ANVIL);
            case TEAM -> set(x, y, z, Material.BEACON);
            case LUCKY -> set(x, y, z, "minecraft:chest[facing=south]");
            case UPGRADE -> set(x, y, z, "minecraft:smithing_table");
            case TRAP -> set(x, y, z, "minecraft:lodestone");
        }
        s.x = x;
        s.y = y;
        s.z = z;
        m.shops.put(s.id, s);
    }
}
