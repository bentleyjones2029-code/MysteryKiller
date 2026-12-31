package com.staticsmp.mysterykiller;

import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.*;

final class EventCommand implements CommandExecutor, TabCompleter {
    private final MysteryKillerPlugin plugin;

    EventCommand(MysteryKillerPlugin plugin) { this.plugin = plugin; }

    private static void say(CommandSender to, String s) { to.sendMessage(Msg.prefixed(s)); }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Game game = plugin.game();
        String sub = args.length == 0 ? "info" : args[0].toLowerCase(Locale.ROOT);
        boolean admin = sender.hasPermission("mysterykiller.admin");
        if (List.of("start", "stop", "reload", "pos").contains(sub) && !admin) {
            say(sender, "You do not have permission.");
            return true;
        }
        Player p = sender instanceof Player x ? x : null;
        if (List.of("join", "leave", "meeting", "vote", "pos").contains(sub) && p == null) {
            say(sender, "Only players can use that.");
            return true;
        }
        switch (sub) {
            case "join" -> {
                if (p.hasPermission("mysterykiller.play")) game.join(p);
                else say(p, "You do not have permission to play.");
            }
            case "leave" -> {
                if (game.isIn(p)) { game.remove(p); say(p, "You left the event."); }
                else say(p, "You are not in the event.");
            }
            case "meeting" -> {
                if (plugin.settings().meetingCommand) game.callMeeting(p);
                else say(p, "Use the emergency button.");
            }
            case "vote" -> game.openBallot(p);
            case "info" -> {
                say(sender, "Status: " + (game.active() ? game.phase.name().toLowerCase(Locale.ROOT) : "not active"));
                say(sender, "Players joined: " + game.players.size() + "/" + plugin.settings().maxPlayers);
                say(sender, "Next scheduled event: " + plugin.nextStartText());
            }
            case "start" -> {
                String rest = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).toLowerCase(Locale.ROOT);
                if (!rest.isEmpty() && !rest.equals("mystery killer")) say(sender, "Use /event start mystery killer");
                else if (game.active()) say(sender, "An event is already running.");
                else if (!game.open()) {
                    say(sender, "Cannot start:");
                    plugin.settings().problems.forEach(x -> say(sender, "- " + x));
                }
            }
            case "stop" -> {
                if (game.active()) game.stop("An admin stopped the event.");
                else say(sender, "No event is running.");
            }
            case "reload" -> {
                if (game.active()) { say(sender, "Stop the event before reloading."); return true; }
                plugin.reloadSettings();
                plugin.schedule();
                if (plugin.settings().problems.isEmpty()) say(sender, "Configuration reloaded. Everything looks good.");
                else plugin.settings().problems.forEach(x -> say(sender, "Fix: " + x));
            }
            case "pos" -> {
                Location l = p.getLocation();
                var target = p.getTargetBlockExact(6);
                String here = String.format(Locale.ROOT, "%.1f %.1f %.1f %.0f %.0f",
                        l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
                say(p, "World: " + l.getWorld().getName());
                p.sendMessage(Msg.gold("Where you stand: \"" + here + "\" (click to copy)")
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.copyToClipboard(here)));
                if (target != null) {
                    String block = target.getX() + " " + target.getY() + " " + target.getZ();
                    p.sendMessage(Msg.gold("Block you look at: \"" + block + "\" (click to copy)")
                            .clickEvent(net.kyori.adventure.text.event.ClickEvent.copyToClipboard(block)));
                }
            }
            default -> say(sender, "/event join, leave, info, meeting, vote" + (admin ? ", start, stop, reload, pos" : ""));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        boolean admin = sender.hasPermission("mysterykiller.admin");
        if (args.length == 1) {
            options.addAll(List.of("join", "leave", "info", "meeting", "vote"));
            if (admin) options.addAll(List.of("start", "stop", "reload", "pos"));
        } else if (admin && args[0].equalsIgnoreCase("start")) {
            if (args.length == 2) options.add("mystery");
            if (args.length == 3) options.add("killer");
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(o -> !o.startsWith(typed));
        return options;
    }
}
