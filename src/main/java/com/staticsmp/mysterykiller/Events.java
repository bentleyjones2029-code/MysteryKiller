package com.staticsmp.mysterykiller;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Locale;

/** Protection rules and input handling. */
final class Events implements Listener {
    private final MysteryKillerPlugin plugin;

    Events(MysteryKillerPlugin plugin) { this.plugin = plugin; }

    private Game game() { return plugin.game(); }

    private boolean in(Entity e) { return e instanceof Player p && game().isIn(p); }

    private boolean arena(Location l) {
        return game().active() && plugin.settings().arenaWorld == l.getWorld() && plugin.settings().keepOutsidersOut;
    }

    private void guard(Cancellable e, Player p) {
        if (in(p) || (arena(p.getLocation()) && !p.hasPermission("mysterykiller.bypass"))) e.setCancelled(true);
    }

    // ---- blocks and items
    @EventHandler(ignoreCancelled = true) public void onBreak(BlockBreakEvent e) { guard(e, e.getPlayer()); }
    @EventHandler(ignoreCancelled = true) public void onPlace(BlockPlaceEvent e) { guard(e, e.getPlayer()); }
    @EventHandler(ignoreCancelled = true) public void onBucketFill(PlayerBucketFillEvent e) { guard(e, e.getPlayer()); }
    @EventHandler(ignoreCancelled = true) public void onBucketEmpty(PlayerBucketEmptyEvent e) { guard(e, e.getPlayer()); }
    @EventHandler(ignoreCancelled = true) public void onDrop(PlayerDropItemEvent e) { if (in(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void onPickup(EntityPickupItemEvent e) { if (in(e.getEntity())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void onArrow(PlayerPickupArrowEvent e) { if (in(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void onSwap(PlayerSwapHandItemsEvent e) { if (in(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void onConsume(PlayerItemConsumeEvent e) { if (in(e.getPlayer())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled = true) public void onExplode(EntityExplodeEvent e) { if (arena(e.getLocation())) e.blockList().clear(); }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!in(p)) { guard(e, p); return; }
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getItem() != null && e.getItem().getType() == Game.BALLOT && game().phase == Game.Phase.MEETING) {
            Bukkit.getScheduler().runTask(plugin, () -> game().openBallot(p));
        } else if (e.getAction() == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null) {
            var block = e.getClickedBlock();
            Bukkit.getScheduler().runTask(plugin, () -> game().useBlock(p, block));
        }
    }

    // ---- players and bodies
    private void useEntity(Cancellable e, Player p, Entity target) {
        boolean body = game().isBody(target);
        if (!in(p)) {
            if (body || in(target)) e.setCancelled(true);
            else guard(e, p);
            return;
        }
        e.setCancelled(true);
        if (body && target instanceof ArmorStand a) game().report(p, a);
        else if (target instanceof Player victim && p.getInventory().getItemInMainHand().getType() == Game.MARK) {
            game().eliminate(p, victim);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUseEntity(PlayerInteractEntityEvent e) {
        if (e instanceof PlayerInteractAtEntityEvent) return;
        if (e.getHand() == EquipmentSlot.HAND) useEntity(e, e.getPlayer(), e.getRightClicked());
        else if (in(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUseEntityAt(PlayerInteractAtEntityEvent e) {
        // Armor stands only send this form of the event.
        if (!(e.getRightClicked() instanceof ArmorStand)) return;
        if (e.getHand() == EquipmentSlot.HAND) useEntity(e, e.getPlayer(), e.getRightClicked());
        else if (in(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler public void onStand(PlayerArmorStandManipulateEvent e) {
        if (in(e.getPlayer()) || game().isBody(e.getRightClicked())) e.setCancelled(true);
    }

    /** All damage involving participants is cancelled; a left click with the mark also eliminates. */
    @EventHandler(priority = EventPriority.LOW)
    public void onDamage(EntityDamageEvent e) {
        Entity victim = e.getEntity();
        if (game().isBody(victim)) e.setCancelled(true);
        if (in(victim)) e.setCancelled(true);
        if (e instanceof EntityDamageByEntityEvent hit) {
            Entity source = hit.getDamager();
            if (source instanceof Projectile pr && pr.getShooter() instanceof Entity shooter) source = shooter;
            if (in(source)) {
                e.setCancelled(true);
                if (source instanceof Player p && victim instanceof Player v
                        && p.getInventory().getItemInMainHand().getType() == Game.MARK) game().eliminate(p, v);
            }
        }
    }

    @EventHandler public void onHunger(FoodLevelChangeEvent e) { if (in(e.getEntity())) e.setCancelled(true); }
    @EventHandler public void onLaunch(ProjectileLaunchEvent e) {
        if (e.getEntity().getShooter() instanceof Player p && in(p)) e.setCancelled(true);
    }

    // ---- inventories
    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !in(p)) return;
        e.setCancelled(true);
        if (e.getView().getTopInventory().getHolder() instanceof Game.Menu menu
                && e.getClickedInventory() == e.getView().getTopInventory()) {
            int slot = e.getSlot();
            // Opening or closing inventories must wait until after the click event.
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (game().isIn(p)) game().clickMenu(p, menu, slot);
            });
        }
    }

    @EventHandler public void onDrag(InventoryDragEvent e) { if (in(e.getWhoClicked())) e.setCancelled(true); }

    @EventHandler public void onOpen(InventoryOpenEvent e) {
        if (in(e.getPlayer()) && !(e.getInventory().getHolder() instanceof Game.Menu)) e.setCancelled(true);
    }

    // ---- movement, teleports, commands
    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!in(p) || !e.hasChangedPosition()) return;
        Game.Seat s = game().seat(p);
        if (game().phase == Game.Phase.MEETING && s != null && s.alive) {
            Location back = e.getFrom().clone();
            back.setYaw(e.getTo().getYaw());
            back.setPitch(e.getTo().getPitch());
            e.setTo(back);
            return;
        }
        double r = plugin.settings().maxRadius;
        Location center = plugin.settings().spawns.get(0);
        if (r > 0 && game().phase == Game.Phase.PLAYING && e.getTo().getWorld() == center.getWorld()
                && e.getTo().distanceSquared(center) > r * r) {
            e.setTo(center);
            Msg.send(p, "Stay inside the arena.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (game().isTeleporting()) return;
        Player p = e.getPlayer();
        if (in(p)) e.setCancelled(true);
        else if (arena(e.getTo()) && e.getFrom().getWorld() != e.getTo().getWorld()
                && !p.hasPermission("mysterykiller.bypass")) {
            e.setCancelled(true);
            Msg.send(p, "The arena is closed while an event is running.");
        }
    }

    @EventHandler(ignoreCancelled = true) public void onPortal(PlayerPortalEvent e) { if (in(e.getPlayer())) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (!in(p) || p.hasPermission("mysterykiller.bypass")) return;
        String name = e.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        if (name.startsWith("mysterykiller:")) name = name.substring("mysterykiller:".length());
        if (!plugin.settings().allowedCommands.contains(name)) {
            e.setCancelled(true);
            Msg.send(p, "Commands are disabled during the event. Use /event leave to exit.");
        }
    }

    // ---- chat (runs off the main thread, so game state is read on the main thread)
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        if (!e.isAsynchronous()) return;
        Player p = e.getPlayer();
        try {
            Bukkit.getScheduler().callSyncMethod(plugin, () -> {
                if (!game().isIn(p)) {
                    // Outsiders' chat is hidden from players during a round.
                    if (game().phase == Game.Phase.PLAYING || game().phase == Game.Phase.MEETING) {
                        e.viewers().removeIf(a -> a instanceof Player v && game().isIn(v));
                    }
                    return null;
                }
                Game.Seat s = game().seat(p);
                if (s != null && !s.alive) {
                    e.viewers().removeIf(a -> a instanceof Player v
                            && (game().seat(v) == null || game().seat(v).alive));
                } else if (s != null && game().phase == Game.Phase.PLAYING && plugin.settings().muteChat) {
                    e.setCancelled(true);
                    Msg.send(p, "Chat opens during meetings.");
                } else if (s != null) {
                    e.viewers().removeIf(a -> a instanceof Player v && !game().isIn(v));
                }
                return null;
            }).get();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException ex) {
            plugin.getLogger().warning("Chat filter failed: " + ex.getCause());
        }
    }

    // ---- disconnects and recovery
    @EventHandler(priority = EventPriority.LOWEST) public void onQuit(PlayerQuitEvent e) { game().remove(e.getPlayer()); }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && !p.isDead()) plugin.recover(p);
        }, 10L);
    }

    @EventHandler public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> plugin.recover(p));
    }

    @EventHandler public void onDeath(PlayerDeathEvent e) {
        // Only reachable through /kill or another plugin. Never drop event items.
        if (!in(e.getEntity())) return;
        e.getDrops().clear();
        e.setKeepInventory(true);
        e.setDroppedExp(0);
        Player p = e.getEntity();
        Bukkit.getScheduler().runTask(plugin, () -> {
            p.spigot().respawn();
            game().remove(p);
        });
    }
}
