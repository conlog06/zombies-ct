package de.crafterteam.zombies.game;

import de.crafterteam.zombies.ZombiesPlugin;
import de.crafterteam.zombies.map.ZMap;
import de.crafterteam.zombies.util.Items;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Alle Spielregeln rund um Partien: Klicks, Schaden, Tod, Spawns, Inventar-Sperre. */
public final class GameListener implements Listener {

    private final ZombiesPlugin plugin;

    public GameListener(ZombiesPlugin plugin) {
        this.plugin = plugin;
    }

    private Game game(Player p) {
        return plugin.games().get(p);
    }

    private Game gameOf(Entity e) {
        Integer id = e.getPersistentDataContainer().get(plugin.gameKey(), PersistentDataType.INTEGER);
        return id == null ? null : plugin.games().byId(id);
    }

    // ── Klicks ───────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        Game g = game(p);
        if (g == null) return;
        if (e.getHand() == EquipmentSlot.OFF_HAND) {
            e.setCancelled(true);
            return;
        }
        e.setCancelled(true);
        ItemStack item = e.getItem();
        String tag = Items.tag(item);
        boolean right = e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK;
        boolean left = e.getAction() == Action.LEFT_CLICK_AIR || e.getAction() == Action.LEFT_CLICK_BLOCK;
        if ("leave".equals(tag) && right) {
            g.leave(p, false);
            if (!plugin.network().handleLeave(p)) plugin.network().toFallback(p);
            return;
        }
        if ("solo".equals(tag) && right) {
            g.startSolo(p);
            return;
        }
        if ("cosmetics".equals(tag) && right) {
            plugin.menus().openCosmetics(p);
            return;
        }
        if ("maps".equals(tag) && right) {
            plugin.menus().openMaps(p);
            return;
        }
        if ("difficulty".equals(tag) && right) {
            // Alle dürfen öffnen (Themen-Abstimmung), Schwierigkeit & Challenge nur der erste Spieler
            plugin.menus().openDifficulty(p, g);
            return;
        }
        if (g.state() != Game.State.RUNNING) return;
        ZPlayer z = g.zp(p);
        if (z == null || !z.alive()) return;
        g.active(z);
        // Aufzüge, Shops & Türen haben Vorrang
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null) {
            Object[] lift = g.elevatorAt(e.getClickedBlock());
            if (lift != null) {
                g.useElevator(z, p, (ZMap.Elevator) lift[0], (ZMap.Stop) lift[1]);
                return;
            }
            ZMap.Shop shop = g.map.shopAt(e.getClickedBlock());
            if (shop != null) {
                g.useShop(z, p, shop);
                return;
            }
            ZMap.Door door = g.map.doorAt(e.getClickedBlock());
            if (door != null && g.tryDoor(z, p, door)) return;
        }
        if (tag != null && tag.startsWith("w")) {
            if (right) plugin.combat().shoot(g, z, p);
            else if (left && Bukkit.getCurrentTick() - z.lastDrop > 2) plugin.combat().reload(z, p, p.getInventory().getHeldItemSlot());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        Game g = game(p);
        if (g == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND || g.state() != Game.State.RUNNING) return;
        ZPlayer z = g.zp(p);
        // Rahmen-Shops (Itemrahmen des Erbauers)
        if (z != null && z.alive() && e.getRightClicked() instanceof org.bukkit.entity.ItemFrame f) {
            ZMap.Shop shop = g.map.shopAt(f.getLocation().getBlock());
            if (shop != null) {
                g.useShop(z, p, shop);
                return;
            }
        }
        String tag = Items.tag(p.getInventory().getItemInMainHand());
        if (z != null && tag != null && tag.startsWith("w")) plugin.combat().shoot(g, z, p);
    }

    @EventHandler
    public void onHeld(PlayerItemHeldEvent e) {
        Player p = e.getPlayer();
        Game g = game(p);
        if (g == null) return;
        ZPlayer z = g.zp(p);
        if (z != null) Bukkit.getScheduler().runTask(plugin, () -> plugin.combat().updateAmmo(z, p));
    }

    // ── Schaden ──────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageBy(EntityDamageByEntityEvent e) {
        Entity victim = e.getEntity();
        Entity damager = e.getDamager();
        LivingEntity source = damager instanceof Projectile pr && pr.getShooter() instanceof LivingEntity le ? le
                : damager instanceof LivingEntity le2 ? le2 : null;
        if (victim instanceof Player vp && Game.GOD.contains(vp.getUniqueId()) && game(vp) != null) {
            e.setCancelled(true);
            return;
        }
        // Spieler → Gegner
        if (source instanceof Player p && !(victim instanceof Player)) {
            Game g = game(p);
            if (g == null) return;
            if (plugin.combat().gunDamage()) return;
            Horde.ZMob m = g.horde.get(victim);
            ZPlayer z = g.zp(p);
            if (m == null || z == null || !z.alive() || damager != p) {
                e.setCancelled(true);
                return;
            }
            String tag = Items.tag(p.getInventory().getItemInMainHand());
            if ("w0".equals(tag)) {
                // Messer: normaler Nahkampf + Gold
                WeaponSlot knife = z.slots[0];
                double health = ((LivingEntity) victim).getHealth();
                double dmg = knife.weapon.damage(knife.level) * (g.weekly(Game.Weekly.GLASKANONE) ? 2 : 1);
                z.damage += Math.min(dmg, health * m.tough);
                dmg /= m.tough;
                if (g.instaKill() && !m.type.boss) dmg = health + 50;
                e.setDamage(dmg);
                z.addGold((int) Math.round(knife.weapon.gold() * g.goldMultiplier()));
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!victim.isDead()) g.horde.updateName(m);
                });
                return;
            }
            e.setCancelled(true);
            if (tag != null && tag.startsWith("w")) plugin.combat().reload(z, p, p.getInventory().getHeldItemSlot());
            return;
        }
        // Gegner → Spieler
        if (victim instanceof Player p) {
            Game g = game(p);
            if (g == null) return;
            if (source instanceof Player) {
                e.setCancelled(true);
                return;
            }
            Horde.ZMob sm = source == null ? null : g.horde.get(source);
            if (sm != null && damager instanceof Projectile) e.setDamage(e.getDamage() * g.bossScale("abilities"));
            if (sm != null && g.weekly(Game.Weekly.GLASKANONE)) e.setDamage(e.getDamage() * 2);
            if (sm != null && !(damager instanceof Projectile)) g.horde.hitPlayer(source, p);
            return;
        }
        // Gegner untereinander (Hexentränke, Explosionen, Feuerbälle) – kein Eigenbeschuss
        if (source != null && gameOf(source) != null && gameOf(victim) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Game g = game(p);
        if (g == null) return;
        ZPlayer z = g.zp(p);
        if (g.state() != Game.State.RUNNING || z == null || !z.alive()) {
            e.setCancelled(true);
            if (e.getCause() == EntityDamageEvent.DamageCause.VOID && g.map.spawn() != null) p.teleport(g.map.spawn());
            return;
        }
        if (Game.GOD.contains(p.getUniqueId()) || Bukkit.getCurrentTick() < z.safeUntil) {
            e.setCancelled(true);
            return;
        }
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID && g.map.spawn() != null) {
            // aus der Map gefallen → zurück statt endlos weiterfallen
            e.setCancelled(true);
            p.setFallDistance(0);
            p.teleport(g.map.spawn());
            return;
        }
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL || e.getCause() == EntityDamageEvent.DamageCause.SUFFOCATION) {
            e.setCancelled(true);
            return;
        }
        if (e.getFinalDamage() >= p.getHealth()) {
            e.setCancelled(true);
            g.down(z, p);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(EntityDeathEvent e) {
        LivingEntity le = e.getEntity();
        if (le instanceof Player) return;
        Game g = gameOf(le);
        if (g == null) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        g.horde.died(le, le.getKiller());
    }

    // ── Welt-Schutz in Map-Welten ────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGH)
    public void onSpawn(CreatureSpawnEvent e) {
        if (plugin.games().byWorld(e.getLocation().getWorld()) == null) return;
        if (e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM
                && e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.COMMAND
                && e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.SPAWNER_EGG) e.setCancelled(true);
    }

    @EventHandler
    public void onExplode(EntityExplodeEvent e) {
        if (plugin.games().byWorld(e.getLocation().getWorld()) != null) e.blockList().clear();
    }

    @EventHandler
    public void onChangeBlock(EntityChangeBlockEvent e) {
        if (!(e.getEntity() instanceof Player) && plugin.games().byWorld(e.getBlock().getWorld()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onIgnite(BlockIgniteEvent e) {
        if (plugin.games().byWorld(e.getBlock().getWorld()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onCombust(EntityCombustEvent e) {
        if (e instanceof EntityCombustByEntityEvent) return;
        if (e.getEntity() instanceof Player) return;
        // Sonne/Lava: Gegner brennen nie von selbst (Feuer-Waffen setzen Brand direkt)
        if (gameOf(e.getEntity()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onTarget(EntityTargetLivingEntityEvent e) {
        Game g = gameOf(e.getEntity());
        if (g == null || e.getTarget() == null) return;
        if (!(e.getTarget() instanceof Player p)) {
            e.setCancelled(true);
            return;
        }
        ZPlayer z = g.zp(p);
        if (z == null || !z.alive() || g.horde.lured(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onProjectileHit(ProjectileHitEvent e) {
        // Granaten
        String gr = e.getEntity().getPersistentDataContainer().get(new org.bukkit.NamespacedKey(plugin, "grenade"), org.bukkit.persistence.PersistentDataType.STRING);
        if (gr != null && e.getEntity().getShooter() instanceof Player thrower) {
            Game g = game(thrower);
            e.setCancelled(true);
            org.bukkit.Location at = e.getHitBlock() != null && e.getHitBlockFace() != null
                    ? e.getHitBlock().getRelative(e.getHitBlockFace()).getLocation().add(0.5, 0.1, 0.5) : e.getEntity().getLocation();
            e.getEntity().remove();
            if (g != null) g.grenadeHit(thrower, gr, at);
            return;
        }
        if (!(e.getEntity().getShooter() instanceof LivingEntity shooter) || !(e.getHitEntity() instanceof Player p)) return;
        Game g = gameOf(shooter);
        if (g != null && g.zp(p) != null) g.horde.arrowHit(shooter, p);
    }

    @EventHandler
    public void onHangingBreak(org.bukkit.event.hanging.HangingBreakEvent e) {
        if (plugin.games().byWorld(e.getEntity().getWorld()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onFrameDamage(org.bukkit.event.entity.EntityDamageEvent e) {
        if (e.getEntity() instanceof org.bukkit.entity.Hanging && plugin.games().byWorld(e.getEntity().getWorld()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onPickupArrow(org.bukkit.event.player.PlayerPickupArrowEvent e) {
        if (game(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (game(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (game(e.getPlayer()) != null) e.setCancelled(true);
    }

    // ── Inventar ─────────────────────────────────────────────────────

    @EventHandler
    public void onFood(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player p && game(p) != null) {
            e.setCancelled(true);
            p.setFoodLevel(20);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        Game g = game(e.getPlayer());
        if (g == null) return;
        e.setCancelled(true);
        // Q = Granate werfen
        ZPlayer z = g.zp(e.getPlayer());
        if (z != null) z.lastDrop = Bukkit.getCurrentTick();   // Wegwerfen löst zusätzlich einen Linksklick aus (= Nachladen)
        if (z != null && g.state() == Game.State.RUNNING) Bukkit.getScheduler().runTask(plugin, () -> g.throwGrenade(z, e.getPlayer()));
    }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Game g = game(e.getPlayer());
        if (g == null) return;
        e.setCancelled(true);
        // F = Ort / Gegner für das Team markieren · Shift + F = Schnellchat
        ZPlayer z = g.zp(e.getPlayer());
        if (z != null && e.getPlayer().isSneaking()) plugin.menus().openQuickChat(e.getPlayer(), g);
        else if (z != null && g.state() == Game.State.RUNNING) g.ping(z, e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p && game(p) != null && e.getClickedInventory() == p.getInventory()) e.setCancelled(true);
    }

    /** Anti-AFK: Bewegung/Umschauen zählt als aktiv. */
    @EventHandler(ignoreCancelled = true)
    public void onMove(org.bukkit.event.player.PlayerMoveEvent e) {
        if (!e.hasChangedOrientation() && !e.hasChangedPosition()) return;
        Game g = game(e.getPlayer());
        if (g == null || g.state() != Game.State.RUNNING) return;
        ZPlayer z = g.zp(e.getPlayer());
        if (z != null && Bukkit.getCurrentTick() - z.lastActive > 20) g.active(z);
    }

    @EventHandler
    public void onServerJoin(org.bukkit.event.player.PlayerJoinEvent e) {
        plugin.games().changed();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Game sp = plugin.games().spectating(e.getPlayer());
        if (sp != null) sp.unspectate(e.getPlayer());
        plugin.cosmetics().forget(e.getPlayer().getUniqueId());
        Game g = game(e.getPlayer());
        if (g == null) return;
        if (g.state() == Game.State.RUNNING && plugin.getConfig().getInt("game.rejoin-seconds", 180) > 0) g.disconnect(e.getPlayer());
        else g.leave(e.getPlayer(), false);
    }

    /** Vanilla loggt jeden Tod eines benannten Mobs – Namen kurz vorher entfernen (spart Log & Leistung). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLethal(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player || !(e.getEntity() instanceof LivingEntity le)) return;
        if (e.getFinalDamage() >= le.getHealth() && le.customName() != null && gameOf(le) != null) le.customName(null);
    }
}
