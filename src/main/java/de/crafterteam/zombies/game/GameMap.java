package de.crafterteam.zombies.game;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.map.ZMap;
import de.crafterteam.zombies.util.Items;
import de.crafterteam.zombies.util.Loc;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapCursor;
import org.bukkit.map.MapCursorCollection;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Orientierungs-Karte einer Map: Grundriss des Stockwerks, auf dem man gerade steht (Wände dunkel, Boden in Blockfarbe),
 * Türen (rot = zu, grün = offen), Fenster (orange), Shops (farbige Punkte) und alle Spieler als Zeiger.
 */
public final class GameMap extends MapRenderer {

    private final ZombiesPlugin plugin;
    private final Game game;
    private final MapView view;
    private double minX, minZ, scale;
    /** Grundriss eines Stockwerks, wird zeilenweise aufgebaut. */
    private static final class Floor {
        final byte[] px = new byte[128 * 128];
        int row;
        boolean missing;
        long retry;
    }

    private static final int ROWS_PER_CALL = 8;
    private static final Map<Integer, Byte> PALETTE = new HashMap<>();

    /** Farbe → Kartenfarbe (die Suche ist teuer, daher gemerkt). */
    @SuppressWarnings("deprecation")
    private static byte pal(int rgb) {
        return PALETTE.computeIfAbsent(rgb, c -> org.bukkit.map.MapPalette.matchColor(new Color(c)));
    }

    private final Map<Integer, Floor> floors = new HashMap<>();
    private final Map<UUID, Long> lastDraw = new HashMap<>();
    private final Map<UUID, Integer> lastFloor = new HashMap<>();

    public GameMap(ZombiesPlugin plugin, Game game) {
        super(true);
        this.plugin = plugin;
        this.game = game;
        World w = game.world();
        view = Bukkit.createMap(w == null ? Bukkit.getWorlds().get(0) : w);
        for (MapRenderer r : view.getRenderers()) view.removeRenderer(r);
        view.addRenderer(this);
        view.setTrackingPosition(false);
        view.setUnlimitedTracking(false);
        bounds();
    }

    private void bounds() {
        World w = game.world();
        double x0 = Double.MAX_VALUE, z0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, z1 = -Double.MAX_VALUE;
        java.util.List<Location> pts = new java.util.ArrayList<>();
        if (game.map.spawn() != null) pts.add(game.map.spawn());
        if (w != null) {
            for (ZMap.Window win : game.map.windows.values()) {
                Location a = Loc.parse(w, win.inside), b = Loc.parse(w, win.spawn);
                if (a != null) pts.add(a);
                if (b != null) pts.add(b);
            }
            for (ZMap.Door d : game.map.doors.values()) pts.add(d.center(w));
            for (ZMap.Shop s : game.map.shops.values()) pts.add(s.loc(w));
        }
        for (Location l : pts) {
            x0 = Math.min(x0, l.getX());
            z0 = Math.min(z0, l.getZ());
            x1 = Math.max(x1, l.getX());
            z1 = Math.max(z1, l.getZ());
        }
        if (pts.isEmpty()) {
            x0 = z0 = -64;
            x1 = z1 = 64;
        }
        double size = Math.max(x1 - x0, z1 - z0) + 8;
        scale = Math.max(0.5, size / 128.0);
        minX = (x0 + x1) / 2 - 64 * scale;
        minZ = (z0 + z1) / 2 - 64 * scale;
    }

    public ItemStack item() {
        ItemStack it = Items.of(Material.FILLED_MAP, "<info><b>Karte</b> <dim>– " + game.map.display,
                "<mut>Zeigt das Stockwerk, auf dem du stehst",
                "<dim>■ <bad>Tür zu  <dim>■ <ok>Tür offen  <dim>■ <#FB923C>Fenster",
                "<dim>● <#60A5FA>Waffe <#C084FC>Perk <#93C5FD>Rüstung <acc>Strom/Maschine");
        MapMeta meta = (MapMeta) it.getItemMeta();
        meta.setMapView(view);
        it.setItemMeta(meta);
        return Items.tag(it, "map");
    }

    private int px(double x) {
        return (int) Math.floor((x - minX) / scale);
    }

    private int pz(double z) {
        return (int) Math.floor((z - minZ) / scale);
    }

    /**
     * Grundriss eines Stockwerks (Fußhöhe y): pro Aufruf nur ein paar Zeilen und nur geladene Chunks –
     * so ruckelt der Server nicht, wenn jemand ein neues Stockwerk betritt.
     * @return true, wenn sich etwas geändert hat
     */
    private boolean build(Floor f, int fy, long now) {
        World w = game.world();
        if (w == null) return false;
        if (f.row >= 128) {
            if (!f.missing || now < f.retry) return false;
            f.row = 0;
            f.missing = false;
        }
        int end = Math.min(128, f.row + ROWS_PER_CALL);
        for (int iz = f.row; iz < end; iz++)
            for (int ix = 0; ix < 128; ix++) {
                int bx = (int) Math.floor(minX + (ix + 0.5) * scale), bz = (int) Math.floor(minZ + (iz + 0.5) * scale);
                int col = 0x101014;
                if (!w.isChunkLoaded(bx >> 4, bz >> 4)) {
                    f.missing = true;
                    if (f.px[iz * 128 + ix] == 0) f.px[iz * 128 + ix] = pal(col);
                    continue;
                }
                // Wand in Kopf-/Fußhöhe?
                Block head = w.getBlockAt(bx, fy + 1, bz), feet = w.getBlockAt(bx, fy, bz);
                if (solid(head) || solid(feet)) {
                    Block b = solid(head) ? head : feet;
                    col = shade(b.getBlockData().getMapColor(), 0.45);
                } else {
                    for (int dy = 1; dy <= 8; dy++) {
                        Block b = w.getBlockAt(bx, fy - dy, bz);
                        if (b.getType().isAir()) continue;
                        if (b.getType() == Material.WATER) {
                            col = 0x3060C0;
                            break;
                        }
                        col = shade(b.getBlockData().getMapColor(), dy == 1 ? 1.0 : Math.max(0.35, 1.0 - dy * 0.12));
                        break;
                    }
                }
                f.px[iz * 128 + ix] = pal(col);
            }
        f.row = end;
        if (end >= 128) f.retry = now + 600;
        return true;
    }

    private final Map<UUID, Integer> floorOf = new HashMap<>();

    /** Stockwerk = erster fester Block unter den Füßen (+1); springen/Treppen ändern es nicht ständig. */
    private int floorOf(Player p) {
        Location l = p.getLocation();
        int y = l.getBlockY();
        for (int dy = 0; dy <= 3; dy++) {
            if (l.getWorld().getBlockAt(l.getBlockX(), y - dy - 1, l.getBlockZ()).getType().isSolid()) {
                int f = y - dy;
                Integer last = floorOf.get(p.getUniqueId());
                if (last != null && Math.abs(last - f) <= 1) return last;   // Stufen/Platten ignorieren
                floorOf.put(p.getUniqueId(), f);
                if (floors.size() > 16) floors.clear();
                return f;
            }
        }
        return floorOf.getOrDefault(p.getUniqueId(), y);
    }

    private static boolean solid(Block b) {
        Material m = b.getType();
        return m.isSolid() && m.isOccluding() || m == Material.BARRIER || m.name().endsWith("_FENCE") || m.name().contains("WALL") && m.isSolid();
    }

    private static int shade(org.bukkit.Color c, double f) {
        int r = (int) Math.min(255, c.getRed() * f), g = (int) Math.min(255, c.getGreen() * f), b = (int) Math.min(255, c.getBlue() * f);
        return (r << 16) | (g << 8) | b;
    }

    private static void dot(byte[] c, int x, int y, int size, Color col) {
        byte v = pal(col.getRGB() & 0xFFFFFF);
        for (int dx = 0; dx < size; dx++)
            for (int dy = 0; dy < size; dy++) {
                int X = x + dx - size / 2, Y = y + dy - size / 2;
                if (X >= 0 && X < 128 && Y >= 0 && Y < 128) c[Y * 128 + X] = v;
            }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void render(@NotNull MapView map, @NotNull MapCanvas canvas, @NotNull Player player) {
        long now = Bukkit.getCurrentTick();
        boolean inWorld = player.getWorld() == game.world();
        int fy = inWorld ? floorOf(player) : (game.map.spawn() == null ? 64 : game.map.spawn().getBlockY());
        UUID id = player.getUniqueId();
        Long last = lastDraw.get(id);
        Floor floor = floors.computeIfAbsent(fy, k -> new Floor());
        boolean built = build(floor, fy, now);
        boolean redraw = built && floor.row % 32 == 0 || last == null || now - last >= 40 || !Integer.valueOf(fy).equals(lastFloor.get(id));
        byte[] frameReady = null;
        if (redraw) {
            lastDraw.put(id, now);
            lastFloor.put(id, fy);
            byte[] frame = floor.px.clone();
            frameReady = frame;
            World w = game.world();
            if (w != null) {
                for (ZMap.Window win : game.map.windows.values()) {
                    Location c = win.center(w);
                    if (Math.abs(c.getY() - fy) > 4) continue;
                    boolean open = game.roomOpen(win.room);
                    dot(frame, px(c.getX()), pz(c.getZ()), 2, open ? new Color(251, 146, 60) : new Color(120, 80, 50));
                }
                for (ZMap.Door d : game.map.doors.values()) {
                    Location c = d.center(w);
                    if (Math.abs(c.getY() - fy) > 5) continue;
                    boolean open = d.blocks.isEmpty() || d.blocks.get(0).block(w).getType().isAir();
                    dot(frame, px(c.getX()), pz(c.getZ()), 3, open ? new Color(74, 222, 128) : new Color(239, 68, 68));
                }
                ZMap.Shop luckyNow = game.activeLucky();
                for (ZMap.Shop s : game.map.shops.values()) {
                    if (Math.abs(s.y - fy) > 4) continue;
                    if (s.type == ZMap.ShopType.LUCKY && luckyNow != null && luckyNow != s) continue;
                    Color col = switch (s.type) {
                        case LUCKY -> new Color(236, 72, 153);
                        case UPGRADE -> new Color(120, 255, 170);
                        case TRAP -> new Color(255, 90, 40);
                        case WEAPON -> new Color(96, 165, 250);
                        case PERK -> new Color(192, 132, 252);
                        case ARMOR -> new Color(147, 197, 253);
                        default -> new Color(250, 204, 21);
                    };
                    dot(frame, px(s.x + 0.5), pz(s.z + 0.5), 2, col);
                }
            }
        }
        if (frameReady != null) {
            for (int i = 0; i < frameReady.length; i++) canvas.setPixel(i % 128, i / 128, frameReady[i]);
        }
        // Zeiger: Spieler (du = weiß, andere = blau, am Boden = rot) & Bosse
        MapCursorCollection cursors = new MapCursorCollection();
        if (inWorld) for (ZPlayer z : game.players()) {
            Player o = z.player();
            if (o == null || o.getWorld() != game.world() || z.state == ZPlayer.State.DEAD) continue;
            MapCursor.Type type = o == player ? MapCursor.Type.PLAYER
                    : z.state == ZPlayer.State.DOWNED ? MapCursor.Type.RED_MARKER : MapCursor.Type.BLUE_MARKER;
            cursor(cursors, o.getLocation(), type, o == player ? null : z.name);
        }
        LivingEntity boss = game.horde.boss();
        if (boss != null) cursor(cursors, boss.getLocation(), MapCursor.Type.RED_X, null);
        canvas.setCursors(cursors);
    }

    @SuppressWarnings("deprecation")
    private void cursor(MapCursorCollection c, Location l, MapCursor.Type type, String caption) {
        int x = (int) Math.round((l.getX() - minX) / scale * 2 - 128), y = (int) Math.round((l.getZ() - minZ) / scale * 2 - 128);
        x = Math.max(-128, Math.min(127, x));
        y = Math.max(-128, Math.min(127, y));
        float yaw = (l.getYaw() % 360 + 360) % 360;
        byte dir = (byte) (Math.round(yaw / 22.5f) & 15);
        c.addCursor(new MapCursor((byte) x, (byte) y, dir, type, true, caption));
    }
}
