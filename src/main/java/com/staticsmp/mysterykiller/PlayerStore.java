package com.staticsmp.mysterykiller;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.logging.Level;

/** Saves each player's state to disk before the event touches it. A saved file is never overwritten. */
final class PlayerStore {
    private final MysteryKillerPlugin plugin;
    private final File dir;

    PlayerStore(MysteryKillerPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "saved-players");
    }

    private File file(Player p) { return new File(dir, p.getUniqueId() + ".yml"); }

    boolean has(Player p) { return file(p).exists(); }

    boolean save(Player p) {
        if (has(p)) return false;
        YamlConfiguration y = new YamlConfiguration();
        y.set("location", p.getLocation());
        ItemStack[] items = p.getInventory().getContents();
        for (int i = 0; i < items.length; i++) {
            if (items[i] != null && !items[i].getType().isAir()) {
                y.set("items." + i, Base64.getEncoder().encodeToString(items[i].serializeAsBytes()));
            }
        }
        y.set("slot", p.getInventory().getHeldItemSlot());
        y.set("health", p.getHealth());
        y.set("food", p.getFoodLevel());
        y.set("saturation", (double) p.getSaturation());
        y.set("gamemode", p.getGameMode().name());
        y.set("level", p.getLevel());
        y.set("exp", (double) p.getExp());
        y.set("allow-flight", p.getAllowFlight());
        y.set("flying", p.isFlying());
        y.set("effects", new ArrayList<>(p.getActivePotionEffects()));
        try {
            Files.createDirectories(dir.toPath());
            File tmp = new File(dir, p.getUniqueId() + ".tmp");
            y.save(tmp);
            Files.move(tmp.toPath(), file(p).toPath(), StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save " + p.getName(), e);
            return false;
        }
    }

    /** Restores and then deletes the saved file. The file is kept if anything fails. */
    boolean restore(Player p) {
        if (!has(p)) return false;
        try {
            YamlConfiguration y = new YamlConfiguration();
            y.load(file(p));
            Location loc = y.getLocation("location");
            if (loc == null || loc.getWorld() == null) throw new IllegalStateException("saved world is not loaded");
            // Read every item before changing anything.
            ItemStack[] items = new ItemStack[p.getInventory().getContents().length];
            for (int i = 0; i < items.length; i++) {
                String data = y.getString("items." + i);
                if (data != null) items[i] = ItemStack.deserializeBytes(Base64.getDecoder().decode(data));
            }
            p.closeInventory();
            if (!plugin.game().teleport(p, loc)) throw new IllegalStateException("teleport was refused");
            p.getInventory().setContents(items);
            p.getInventory().setHeldItemSlot(y.getInt("slot"));
            p.setGameMode(GameMode.valueOf(y.getString("gamemode", "SURVIVAL")));
            for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
            for (Object o : y.getList("effects", List.of())) {
                if (o instanceof PotionEffect e) p.addPotionEffect(e);
            }
            AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
            double limit = max == null ? 20 : max.getValue();
            p.setHealth(Math.max(0.5, Math.min(limit, y.getDouble("health", 20))));
            p.setFoodLevel(y.getInt("food", 20));
            p.setSaturation((float) y.getDouble("saturation"));
            p.setLevel(y.getInt("level"));
            p.setExp((float) y.getDouble("exp"));
            p.setAllowFlight(y.getBoolean("allow-flight"));
            p.setFlying(y.getBoolean("allow-flight") && y.getBoolean("flying"));
            p.setFallDistance(0);
            p.setFireTicks(0);
            p.saveData();
            Files.delete(file(p).toPath());
            return true;
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Could not restore " + p.getName()
                    + ". Their saved file is kept in " + dir.getPath(), e);
            return false;
        }
    }
}
