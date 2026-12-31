package com.staticsmp.mysterykiller;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class MysteryKillerPlugin extends JavaPlugin {
    private Settings settings;
    private PlayerStore store;
    private Game game;
    private long nextStart;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        store = new PlayerStore(this);
        game = new Game(this, store);
        Events events = new Events(this);
        Bukkit.getPluginManager().registerEvents(events, this);
        EventCommand command = new EventCommand(this);
        getCommand("event").setExecutor(command);
        getCommand("event").setTabCompleter(command);
        // Wait one tick so every world, including Multiverse worlds, has loaded.
        Bukkit.getScheduler().runTask(this, () -> {
            reloadSettings();
            settings.problems.forEach(x -> getLogger().warning("Setup: " + x));
            Bukkit.getOnlinePlayers().forEach(this::recover);
        });
        schedule();
        Bukkit.getScheduler().runTaskTimer(this, this::clock, 20L, 20L);
    }

    @Override
    public void onDisable() {
        if (game != null) game.stop("The server is stopping, so the event has ended.");
    }

    /** Gives back anything still saved from a crash or a failed restore. */
    void recover(Player p) {
        if (!game.isIn(p) && store.has(p) && store.restore(p)) {
            Msg.send(p, "Your inventory and location from the last event were restored.");
        }
    }

    void reloadSettings() {
        reloadConfig();
        settings = Settings.load(getConfig());
    }

    void schedule() {
        reloadConfig();
        nextStart = System.currentTimeMillis() + Math.max(1, getConfig().getInt("schedule.interval-minutes", 60)) * 60_000L;
    }

    private void clock() {
        if (settings == null || !settings.scheduleEnabled) return;
        long left = Math.round((nextStart - System.currentTimeMillis()) / 1000.0);
        if (left <= 0) {
            nextStart += settings.intervalMinutes * 60_000L;
            if (!game.active() && !game.open()) getLogger().warning("Scheduled event skipped: " + settings.problems);
        } else if (!game.active() && settings.problems.isEmpty() && settings.warnings.contains((int) left)) {
            Bukkit.getServer().sendMessage(Msg.prefixed("Mystery Killer begins in "
                    + (left >= 60 ? left / 60 + " minute(s)" : left + " seconds") + "!"));
        }
    }

    Settings settings() { return settings; }
    Game game() { return game; }

    String nextStartText() {
        if (settings == null || !settings.scheduleEnabled) return "automatic events are off";
        long s = Math.max(0, (nextStart - System.currentTimeMillis()) / 1000);
        return (s / 60) + "m " + (s % 60) + "s";
    }
}
