package com.staticsmp.mysterykiller;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.*;

final class Settings {
    enum Type { GENERATOR, DELIVERY, SEQUENCE, PUZZLE, STATION }

    record Task(String id, Type type, String name, List<Location> blocks, int amount, Material item) {}

    final List<String> problems = new ArrayList<>();
    boolean scheduleEnabled, keepOutsidersOut, meetingCommand, muteChat, timeLimitKillerWins;
    int intervalMinutes, minPlayers, maxPlayers, joinSeconds, roundSeconds, intermissionSeconds,
            discussionSeconds, votingSeconds, killCooldown, meetingCooldown, meetingsPerPlayer, tasksPerPlayer;
    double killRange, maxRadius;
    List<Integer> warnings;
    Location lobby, button;
    World arenaWorld;
    List<Location> spawns, meetingSpots;
    final NavigableMap<Integer, Integer> killers = new TreeMap<>();
    final Set<String> allowedCommands = new HashSet<>();
    final List<Task> tasks = new ArrayList<>();

    static Settings load(FileConfiguration c) {
        Settings s = new Settings();
        if (!c.getBoolean("setup-complete")) s.problems.add("setup-complete is still false in config.yml");
        s.scheduleEnabled = c.getBoolean("schedule.enabled", true);
        s.intervalMinutes = Math.max(1, c.getInt("schedule.interval-minutes", 60));
        s.warnings = c.getIntegerList("schedule.warnings-seconds");
        s.minPlayers = Math.max(3, c.getInt("players.minimum", 4));
        s.maxPlayers = Math.max(s.minPlayers, Math.min(45, c.getInt("players.maximum", 16)));
        s.joinSeconds = Math.max(10, c.getInt("timings.join-seconds", 30));
        s.roundSeconds = Math.max(60, c.getInt("timings.round-seconds", 480));
        s.intermissionSeconds = Math.max(3, c.getInt("timings.intermission-seconds", 10));
        s.discussionSeconds = Math.max(0, c.getInt("timings.discussion-seconds", 30));
        s.votingSeconds = Math.max(10, c.getInt("timings.voting-seconds", 45));
        s.killCooldown = Math.max(0, c.getInt("timings.elimination-cooldown-seconds", 25));
        s.meetingCooldown = Math.max(0, c.getInt("timings.meeting-cooldown-seconds", 20));
        s.timeLimitKillerWins = !"crew".equalsIgnoreCase(c.getString("rules.time-limit-winner", "killer"));
        s.meetingsPerPlayer = Math.max(0, c.getInt("rules.meetings-per-player", 1));
        s.meetingCommand = c.getBoolean("rules.meeting-command-enabled", true);
        s.killRange = c.getDouble("rules.elimination-range", 3.0);
        s.muteChat = c.getBoolean("rules.mute-chat-during-play", true);
        s.tasksPerPlayer = Math.max(1, c.getInt("rules.tasks-per-player", 3));
        for (Map<?, ?> m : c.getMapList("rules.killers")) {
            if (m.get("min-players") instanceof Number a && m.get("killers") instanceof Number b) {
                s.killers.put(a.intValue(), b.intValue());
            }
        }
        for (String cmd : c.getStringList("allowed-commands")) s.allowedCommands.add(cmd.toLowerCase(Locale.ROOT));
        s.allowedCommands.add("event");

        World lobbyWorld = s.world(c.getString("lobby.world"), "lobby.world");
        s.lobby = s.loc(lobbyWorld, c.getString("lobby.spawn"), "lobby.spawn");
        s.arenaWorld = s.world(c.getString("arena.world"), "arena.world");
        s.spawns = s.locs(s.arenaWorld, c.getStringList("arena.spawns"), "arena.spawns");
        s.meetingSpots = s.locs(s.arenaWorld, c.getStringList("arena.meeting-spots"), "arena.meeting-spots");
        s.button = s.loc(s.arenaWorld, c.getString("arena.emergency-button"), "arena.emergency-button");
        s.maxRadius = c.getDouble("arena.max-radius", 0);
        s.keepOutsidersOut = c.getBoolean("arena.keep-outsiders-out", true);

        ConfigurationSection all = c.getConfigurationSection("tasks");
        if (all != null) for (String id : all.getKeys(false)) s.task(id, all.getConfigurationSection(id));
        if (s.tasks.isEmpty()) s.problems.add("no valid tasks are configured");
        return s;
    }

    private void task(String id, ConfigurationSection t) {
        if (t == null) return;
        String path = "tasks." + id;
        Type type;
        try {
            type = Type.valueOf(t.getString("type", "").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problems.add(path + ".type is not a known task type");
            return;
        }
        List<Location> blocks = new ArrayList<>();
        int amount = 1;
        Material item = null;
        switch (type) {
            case SEQUENCE -> {
                blocks = locs(arenaWorld, t.getStringList("buttons"), path + ".buttons");
                if (blocks.size() < 2) { problems.add(path + " needs at least 2 buttons"); return; }
            }
            case DELIVERY -> {
                Location from = loc(arenaWorld, t.getString("pickup"), path + ".pickup");
                Location to = loc(arenaWorld, t.getString("dropoff"), path + ".dropoff");
                if (from == null || to == null) return;
                blocks.add(from);
                blocks.add(to);
                item = Material.matchMaterial(t.getString("item", "COAL_BLOCK"));
                if (item == null || !item.isItem()) { problems.add(path + ".item is not an item"); return; }
            }
            default -> {
                Location b = loc(arenaWorld, t.getString("block"), path + ".block");
                if (b == null) return;
                blocks.add(b);
                if (type == Type.GENERATOR) amount = Math.max(1, t.getInt("clicks", 8));
                if (type == Type.STATION) amount = Math.max(1, t.getInt("seconds", 6));
            }
        }
        tasks.add(new Task(id, type, t.getString("name", id), blocks, amount, item));
    }

    /** Looks a world up, asking Multiverse to load it if it is not loaded yet. */
    private World world(String name, String path) {
        if (name == null) { problems.add(path + " is missing"); return null; }
        World w = Bukkit.getWorld(name);
        if (w == null && Bukkit.getPluginManager().isPluginEnabled("Multiverse-Core")
                && name.matches("[A-Za-z0-9_./-]+")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "mv load " + name);
            w = Bukkit.getWorld(name);
        }
        if (w == null) problems.add(path + ": world '" + name + "' is not loaded");
        return w;
    }

    private Location loc(World w, String text, String path) {
        if (text == null) { problems.add(path + " is missing"); return null; }
        String[] p = text.trim().split("\\s+");
        try {
            if (p.length != 3 && p.length != 5) throw new NumberFormatException();
            float yaw = p.length == 5 ? Float.parseFloat(p[3]) : 0;
            float pitch = p.length == 5 ? Float.parseFloat(p[4]) : 0;
            return new Location(w, Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]), yaw, pitch);
        } catch (NumberFormatException e) {
            problems.add(path + " should look like \"x y z\" or \"x y z yaw pitch\"");
            return null;
        }
    }

    private List<Location> locs(World w, List<String> texts, String path) {
        List<Location> out = new ArrayList<>();
        for (String t : texts) {
            Location l = loc(w, t, path);
            if (l != null) out.add(l);
        }
        if (out.isEmpty()) problems.add(path + " is empty");
        return out;
    }
}
