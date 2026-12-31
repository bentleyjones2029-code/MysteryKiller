package com.staticsmp.mysterykiller;

import com.destroystokyo.paper.profile.PlayerProfile;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.util.*;

/** The whole event runs from one once-per-second timer. */
final class Game {
    enum Phase { IDLE, JOINING, PLAYING, MEETING, INTERMISSION }

    static final int ROUNDS = 3;
    static final Material MARK = Material.ENDER_EYE;
    static final Material BALLOT = Material.PAPER;

    /** Per-round state. A new one is made every round. */
    static final class Seat {
        boolean killer, alive = true;
        final List<Settings.Task> todo = new ArrayList<>();
        int done, total, meetingsLeft;
        long killReady;
        final Map<String, Integer> progress = new HashMap<>();
        final Map<String, List<Integer>> sequences = new HashMap<>();
        Settings.Task station;
        int stationLeft;
    }

    static final class Menu implements InventoryHolder {
        final Settings.Task task; // null for the voting menu
        final Map<Integer, UUID> targets = new HashMap<>();
        int next = 1;
        Inventory inventory;
        Menu(Settings.Task task) { this.task = task; }
        @Override public Inventory getInventory() { return inventory; }
    }

    private final MysteryKillerPlugin plugin;
    private final PlayerStore store;
    private final NamespacedKey bodyKey;
    private final Random random = new Random();

    Phase phase = Phase.IDLE;
    final Set<UUID> players = new LinkedHashSet<>();
    final Map<UUID, Seat> seats = new HashMap<>();
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Map<ArmorStand, UUID> bodies = new HashMap<>();
    private final Map<UUID, UUID> votes = new HashMap<>();
    private final Map<UUID, Integer> scores = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final BossBar bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
    private BukkitTask ticker;
    private int round, secondsLeft, roundLeft, knownAlive, crewWins, killerWins;
    private long meetingReady;
    private boolean teleporting;

    Game(MysteryKillerPlugin plugin, PlayerStore store) {
        this.plugin = plugin;
        this.store = store;
        this.bodyKey = new NamespacedKey(plugin, "body");
    }

    private Settings cfg() { return plugin.settings(); }
    boolean active() { return phase != Phase.IDLE; }
    boolean isIn(Player p) { return players.contains(p.getUniqueId()); }
    boolean isTeleporting() { return teleporting; }
    Seat seat(Player p) { return seats.get(p.getUniqueId()); }
    boolean isBody(org.bukkit.entity.Entity e) { return e.getPersistentDataContainer().has(bodyKey); }

    private List<Player> online() {
        List<Player> list = new ArrayList<>();
        for (UUID id : players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) list.add(p);
        }
        return list;
    }

    private void tell(String s) { for (Player p : online()) Msg.send(p, s); }
    private void announce(String s) { Bukkit.getServer().sendMessage(Msg.prefixed(s)); }
    private void sounds(String key, float pitch) { for (Player p : online()) Msg.sound(p, key, pitch); }

    boolean teleport(Player p, Location to) {
        teleporting = true;
        try {
            p.leaveVehicle();
            return p.teleport(to);
        } finally {
            teleporting = false;
        }
    }

    // ---------------------------------------------------------------- joining and leaving

    /** Returns false with the reasons in cfg().problems if the event cannot start. */
    boolean open() {
        if (active()) return false;
        plugin.reloadSettings();
        if (!cfg().problems.isEmpty()) return false;
        phase = Phase.JOINING;
        round = 0;
        crewWins = 0;
        killerWins = 0;
        scores.clear();
        names.clear();
        secondsLeft = cfg().joinSeconds;
        announce("Mystery Killer is beginning! Type /event join within " + secondsLeft + " seconds.");
        for (Player p : Bukkit.getOnlinePlayers()) Msg.sound(p, "block.bell.use", 1f);
        ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        return true;
    }

    void join(Player p) {
        if (phase != Phase.JOINING) { Msg.send(p, "Joining is only open during the countdown before an event."); return; }
        if (isIn(p)) { Msg.send(p, "You have already joined."); return; }
        if (players.size() >= cfg().maxPlayers) { Msg.send(p, "The event is full."); return; }
        if (p.isDead()) { Msg.send(p, "Respawn first, then join."); return; }
        p.closeInventory(); // returns cursor and crafting grid items before saving
        if (store.has(p) && !store.restore(p)) { Msg.send(p, "Your earlier items are still saved. Ask an admin for help."); return; }
        p.leaveVehicle();
        if (!store.save(p)) { Msg.send(p, "Your inventory could not be saved, so you were not added."); return; }
        if (!teleport(p, cfg().lobby)) { store.restore(p); Msg.send(p, "Could not teleport you to the lobby."); return; }
        players.add(p.getUniqueId());
        names.put(p.getUniqueId(), p.getName());
        reset(p);
        p.showBossBar(bar);
        Msg.send(p, "You joined Mystery Killer!");
        tell(p.getName() + " is waiting. Players: " + players.size() + "/" + cfg().maxPlayers);
    }

    private void reset(Player p) {
        p.closeInventory();
        p.getInventory().clear();
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        p.setGameMode(GameMode.ADVENTURE);
        p.setAllowFlight(false);
        p.setFlying(false);
        p.setCollidable(true);
        p.setFoodLevel(20);
        p.setHealth(Math.min(20, p.getHealth() <= 0 ? 20 : p.getHealth()));
        p.setFireTicks(0);
        p.setLevel(0);
        p.setExp(0);
    }

    /** Takes a player out and gives everything back. Used for /event leave, quits and the end of events. */
    void remove(Player p) {
        if (!players.remove(p.getUniqueId())) return;
        Seat s = seats.remove(p.getUniqueId());
        votes.remove(p.getUniqueId());
        votes.values().removeIf(p.getUniqueId()::equals);
        scores.remove(p.getUniqueId());
        cleanPlayer(p);
        if (s != null && (phase == Phase.PLAYING || phase == Phase.MEETING)) {
            tell(p.getName() + " left the round.");
            knownAlive = (int) seats.values().stream().filter(x -> x.alive).count();
            checkWin();
            if (phase == Phase.MEETING) refreshBallots();
        }
    }

    private void cleanPlayer(Player p) {
        p.hideBossBar(bar);
        boards.remove(p.getUniqueId());
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        p.setCollidable(true);
        p.clearTitle();
        if (!store.restore(p)) Msg.send(p, "Your saved items could not be restored yet. They are safe; tell an admin.");
    }

    /** Stops the event at any point and returns everyone. */
    void stop(String reason) {
        if (!active()) return;
        phase = Phase.IDLE;
        if (ticker != null) ticker.cancel();
        clearBodies();
        for (Player p : online()) cleanPlayer(p);
        players.clear();
        seats.clear();
        votes.clear();
        announce(reason);
    }

    // ---------------------------------------------------------------- timer

    private void tick() {
        switch (phase) {
            case JOINING -> {
                showBar("Mystery Killer starts in " + secondsLeft + "s", secondsLeft, cfg().joinSeconds);
                if (secondsLeft <= 10 && secondsLeft > 0) {
                    announce("Starting in " + secondsLeft + "...");
                    sounds("block.note_block.pling", 1f);
                } else if (secondsLeft > 0 && secondsLeft % 10 == 0) {
                    announce(secondsLeft + " seconds left to /event join.");
                }
                if (secondsLeft-- <= 0) {
                    if (players.size() < cfg().minPlayers) {
                        stop("Not enough players (" + players.size() + "/" + cfg().minPlayers + "). Event cancelled.");
                    } else startRound();
                }
            }
            case PLAYING -> {
                roundLeft--;
                showBar("Round " + round + "/" + ROUNDS + " - " + time(roundLeft), roundLeft, cfg().roundSeconds);
                for (Player p : online()) { tickStation(p); hud(p); }
                if (roundLeft <= 0) endRound(!cfg().timeLimitKillerWins, "Time ran out.");
            }
            case MEETING -> {
                secondsLeft--;
                boolean talking = secondsLeft > cfg().votingSeconds;
                showBar(talking ? "Discuss! Voting in " + (secondsLeft - cfg().votingSeconds) + "s" : "Vote! " + secondsLeft + "s",
                        secondsLeft, cfg().discussionSeconds + cfg().votingSeconds);
                if (secondsLeft == cfg().votingSeconds) openVoting();
                if (!talking && secondsLeft <= 5 && secondsLeft > 0) sounds("block.note_block.hat", 1.5f);
                if (secondsLeft <= 0) finishMeeting();
            }
            case INTERMISSION -> {
                secondsLeft--;
                showBar("Next round in " + secondsLeft + "s", secondsLeft, cfg().intermissionSeconds);
                if (secondsLeft <= 0) {
                    if (round >= ROUNDS) finishEvent();
                    else if (players.size() < cfg().minPlayers) stop("Too few players to continue. Event ended early.");
                    else startRound();
                }
            }
            case IDLE -> { }
        }
    }

    private void showBar(String text, int left, int total) {
        bar.name(Msg.gold(text));
        bar.progress(Math.max(0f, Math.min(1f, left / (float) Math.max(1, total))));
    }

    private static String time(int s) { return String.format("%d:%02d", Math.max(0, s) / 60, Math.max(0, s) % 60); }

    // ---------------------------------------------------------------- rounds

    private void startRound() {
        List<Player> list = online();
        round++;
        phase = Phase.PLAYING;
        roundLeft = cfg().roundSeconds;
        clearBodies();
        seats.clear();
        votes.clear();
        long now = System.currentTimeMillis();
        meetingReady = now + cfg().meetingCooldown * 1000L;
        List<Player> shuffled = new ArrayList<>(list);
        Collections.shuffle(shuffled, random);
        int killers = GameLogic.killerCount(list.size(), cfg().killers);
        for (int i = 0; i < shuffled.size(); i++) {
            Player p = shuffled.get(i);
            Seat s = new Seat();
            s.killer = i < killers;
            s.meetingsLeft = cfg().meetingsPerPlayer;
            s.killReady = now + cfg().killCooldown * 1000L;
            List<Settings.Task> pool = new ArrayList<>(cfg().tasks);
            Collections.shuffle(pool, random);
            s.todo.addAll(pool.subList(0, Math.min(cfg().tasksPerPlayer, pool.size())));
            s.total = s.todo.size();
            seats.put(p.getUniqueId(), s);
        }
        knownAlive = list.size();
        announce("Round " + round + "/" + ROUNDS + " begins!");
        List<Location> spawns = cfg().spawns;
        for (int i = 0; i < list.size(); i++) {
            Player p = list.get(i);
            Seat s = seats.get(p.getUniqueId());
            reset(p);
            teleport(p, spawns.get(i % spawns.size()));
            if (s.killer) p.getInventory().setItem(0, named(MARK, "Mystery Mark (right-click a player)"));
            p.showTitle(Title.title(
                    s.killer ? Msg.purple("Mystery Killer") : Msg.gold("Crewmate"),
                    Msg.gold(s.killer ? "Eliminate the crew in secret" : "Finish tasks and find the killer")));
            Msg.sound(p, s.killer ? "entity.enderman.stare" : "entity.player.levelup", 1f);
            Msg.send(p, (s.killer ? "You are the Mystery Killer. Your task list is a cover story: " : "Your tasks: ")
                    + String.join(", ", s.todo.stream().map(Settings.Task::name).toList()));
            hud(p);
        }
    }

    private int[] taskTotals() {
        int done = 0, total = 0;
        for (Seat s : seats.values()) {
            if (s.killer) continue;
            done += s.done;
            total += s.total;
        }
        return new int[]{done, total};
    }

    private void checkWin() {
        if (phase != Phase.PLAYING && phase != Phase.MEETING) return;
        int k = 0, c = 0;
        for (Seat s : seats.values()) {
            if (!s.alive) continue;
            if (s.killer) k++; else c++;
        }
        int[] t = taskTotals();
        GameLogic.Winner w = GameLogic.winner(k, c, t[0], t[1]);
        if (w != GameLogic.Winner.NONE) endRound(w == GameLogic.Winner.CREW, "");
    }

    private void endRound(boolean crewWon, String why) {
        phase = Phase.INTERMISSION;
        secondsLeft = cfg().intermissionSeconds;
        if (crewWon) crewWins++; else killerWins++;
        List<String> killerNames = new ArrayList<>();
        seats.forEach((id, s) -> {
            if (s.killer) killerNames.add(names.get(id));
            if (s.killer != crewWon) scores.merge(id, 1, Integer::sum);
        });
        announce((why.isEmpty() ? "" : why + " ") + "Round " + round + "/" + ROUNDS + ": "
                + (crewWon ? "the Crewmates win!" : "the Mystery Killer wins!")
                + " The Mystery Killer was " + String.join(", ", killerNames) + ".");
        sounds(crewWon ? "ui.toast.challenge_complete" : "entity.wither.spawn", 1f);
        clearBodies();
        seats.clear();
        votes.clear();
        for (Player p : online()) {
            reset(p);
            teleport(p, cfg().lobby);
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            boards.remove(p.getUniqueId());
        }
    }

    private void finishEvent() {
        int best = scores.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        List<String> top = scores.entrySet().stream().filter(e -> e.getValue() == best)
                .map(e -> names.get(e.getKey())).toList();
        stop("Event over! Crewmates won " + crewWins + " round(s), Mystery Killers won " + killerWins + "."
                + (best > 0 ? " Top players (" + best + " round wins): " + String.join(", ", top) : ""));
    }

    // ---------------------------------------------------------------- eliminating and reporting

    void eliminate(Player killer, Player victim) {
        Seat k = seat(killer), v = seat(victim);
        if (phase != Phase.PLAYING || k == null || v == null || !k.killer || !k.alive || v.killer || !v.alive) return;
        if (killer.getLocation().getWorld() != victim.getLocation().getWorld()
                || killer.getLocation().distance(victim.getLocation()) > cfg().killRange
                || !killer.hasLineOfSight(victim)) return;
        long wait = (k.killReady - System.currentTimeMillis() + 999) / 1000;
        if (wait > 0) { killer.sendActionBar(Msg.purple("Cooldown: " + wait + "s")); return; }
        k.killReady = System.currentTimeMillis() + cfg().killCooldown * 1000L;
        spawnBody(victim);
        Msg.sound(killer, "block.amethyst_block.break", 0.6f);
        victim.showTitle(Title.title(Msg.purple("You were eliminated"), Msg.gold("Stay as a ghost and finish your tasks")));
        Msg.sound(victim, "entity.illusioner.mirror_move", 1f);
        ghost(victim, v);
        checkWin();
    }

    private void ghost(Player p, Seat s) {
        s.alive = false;
        s.station = null;
        p.closeInventory();
        p.getInventory().remove(MARK);
        p.getInventory().remove(BALLOT);
        p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, PotionEffect.INFINITE_DURATION, 0, false, false));
        p.setCollidable(false);
        p.setAllowFlight(true);
    }

    private void spawnBody(Player victim) {
        ArmorStand body = victim.getWorld().spawn(victim.getLocation(), ArmorStand.class, a -> {
            a.setPersistent(false);
            a.setInvulnerable(true);
            a.setGravity(false);
            a.setBasePlate(false);
            a.setSmall(true);
            a.getPersistentDataContainer().set(bodyKey, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
            a.customName(Msg.purple("Eliminated: " + victim.getName() + " (right-click to report)"));
            a.setCustomNameVisible(true);
            a.getEquipment().setHelmet(head(victim.getPlayerProfile(), victim.getName()));
        });
        bodies.put(body, victim.getUniqueId());
    }

    private void clearBodies() {
        bodies.keySet().forEach(ArmorStand::remove);
        bodies.clear();
    }

    void report(Player p, ArmorStand body) {
        Seat s = seat(p);
        UUID victim = bodies.get(body);
        if (phase != Phase.PLAYING || s == null || !s.alive || victim == null) return;
        meeting(p.getName() + " reported that " + names.get(victim) + " was eliminated!");
    }

    void callMeeting(Player p) {
        Seat s = seat(p);
        if (phase != Phase.PLAYING || s == null) { Msg.send(p, "You cannot call a meeting now."); return; }
        if (!s.alive) { Msg.send(p, "Ghosts cannot call meetings."); return; }
        long wait = (meetingReady - System.currentTimeMillis() + 999) / 1000;
        if (wait > 0) { Msg.send(p, "Meetings are available in " + wait + "s."); return; }
        if (s.meetingsLeft <= 0) { Msg.send(p, "You have no emergency meetings left this round."); return; }
        s.meetingsLeft--;
        meeting(p.getName() + " called an emergency meeting!");
    }

    // ---------------------------------------------------------------- meetings

    private void meeting(String why) {
        phase = Phase.MEETING;
        secondsLeft = cfg().discussionSeconds + cfg().votingSeconds;
        votes.clear();
        clearBodies();
        knownAlive = (int) seats.values().stream().filter(x -> x.alive).count();
        int i = 0;
        for (Player p : online()) {
            Seat s = seat(p);
            if (s == null) continue;
            s.station = null;
            p.closeInventory();
            if (s.alive) {
                teleport(p, cfg().meetingSpots.get(i++ % cfg().meetingSpots.size()));
                p.getInventory().setItem(8, named(BALLOT, "Ballot (right-click to vote)"));
            }
            p.showTitle(Title.title(Msg.gold("Meeting"), Msg.purple(why)));
            Msg.send(p, why);
            hud(p);
        }
        sounds("block.bell.use", 0.8f);
        if (cfg().discussionSeconds == 0) openVoting();
    }

    private void openVoting() {
        tell("Voting is open.");
        for (Player p : online()) openBallot(p);
    }

    void openBallot(Player p) {
        Seat s = seat(p);
        if (phase != Phase.MEETING || s == null || !s.alive) return;
        if (secondsLeft > cfg().votingSeconds) { Msg.send(p, "Voting has not opened yet."); return; }
        if (votes.containsKey(p.getUniqueId())) { Msg.send(p, "You already voted."); return; }
        Menu menu = new Menu(null);
        menu.inventory = Bukkit.createInventory(menu, 54, Msg.purple("Vote: who is the killer?"));
        int slot = 0;
        for (Player other : online()) {
            Seat o = seat(other);
            if (o == null || !o.alive || slot >= 45) continue;
            menu.targets.put(slot, other.getUniqueId());
            menu.inventory.setItem(slot++, head(other.getPlayerProfile(), other.getName()));
        }
        menu.inventory.setItem(49, named(Material.BARRIER, "Skip vote"));
        p.openInventory(menu.inventory);
    }

    private void refreshBallots() {
        for (Player p : online()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m && m.task == null) {
                p.closeInventory();
                openBallot(p);
            }
        }
    }

    private void vote(Player p, Menu menu, int slot) {
        Seat s = seat(p);
        if (phase != Phase.MEETING || s == null || !s.alive || votes.containsKey(p.getUniqueId())) return;
        UUID target = menu.targets.get(slot);
        if (target == null && slot != 49) return;
        if (target != null && (seats.get(target) == null || !seats.get(target).alive)) return;
        votes.put(p.getUniqueId(), target);
        p.closeInventory();
        Msg.sound(p, "ui.button.click", 1f);
        long alive = seats.values().stream().filter(x -> x.alive).count();
        tell(p.getName() + " has voted (" + votes.size() + "/" + alive + ")");
        if (votes.size() >= alive) finishMeeting();
    }

    private void finishMeeting() {
        if (phase != Phase.MEETING) return;
        UUID out = GameLogic.tally(votes);
        for (Player p : online()) {
            p.closeInventory();
            p.getInventory().remove(BALLOT);
        }
        Seat s = out == null ? null : seats.get(out);
        if (s == null) {
            tell("No one was eliminated (tie, skip or no votes).");
        } else {
            tell(names.get(out) + " was voted out. They " + (s.killer ? "WERE" : "were NOT") + " the Mystery Killer.");
            Player p = Bukkit.getPlayer(out);
            if (p != null) ghost(p, s);
        }
        votes.clear();
        sounds("block.anvil.land", 1.2f);
        phase = Phase.PLAYING;
        long now = System.currentTimeMillis();
        meetingReady = now + cfg().meetingCooldown * 1000L;
        for (Seat x : seats.values()) x.killReady = now + cfg().killCooldown * 1000L;
        knownAlive = (int) seats.values().stream().filter(x -> x.alive).count();
        checkWin();
    }

    // ---------------------------------------------------------------- tasks

    private static boolean same(Location a, Block b) {
        return a.getWorld() == b.getWorld() && a.getBlockX() == b.getX() && a.getBlockY() == b.getY() && a.getBlockZ() == b.getZ();
    }

    void useBlock(Player p, Block b) {
        Seat s = seat(p);
        if (phase != Phase.PLAYING || s == null) return;
        if (same(cfg().button, b)) { callMeeting(p); return; }
        for (Settings.Task t : s.todo) {
            for (int i = 0; i < t.blocks().size(); i++) {
                if (same(t.blocks().get(i), b)) { work(p, s, t, i); return; }
            }
        }
    }

    private void work(Player p, Seat s, Settings.Task t, int index) {
        if (s.killer) { p.sendActionBar(Msg.purple("You pretend to work on: " + t.name())); return; }
        switch (t.type()) {
            case GENERATOR -> {
                int n = s.progress.merge(t.id(), 1, Integer::sum);
                Msg.sound(p, "block.anvil.use", 1.6f);
                p.sendActionBar(Msg.gold(t.name() + ": " + n + "/" + t.amount()));
                if (n >= t.amount()) complete(p, s, t);
            }
            case DELIVERY -> {
                boolean carrying = s.progress.containsKey(t.id());
                // Kept outside the hotbar so a ghost is never seen holding it.
                int slot = 9 + Math.min(26, cfg().tasks.indexOf(t));
                if (index == 0 && !carrying) {
                    s.progress.put(t.id(), 1);
                    p.getInventory().setItem(slot, named(t.item(), "Delivery: " + t.name()));
                    Msg.send(p, "Item collected. Take it to the drop-off.");
                } else if (index == 1 && carrying) {
                    p.getInventory().setItem(slot, null);
                    complete(p, s, t);
                } else {
                    p.sendActionBar(Msg.gold(carrying ? "Take it to the drop-off" : "Collect the item first"));
                }
            }
            case SEQUENCE -> {
                List<Integer> order = s.sequences.computeIfAbsent(t.id(), k -> {
                    List<Integer> o = new ArrayList<>();
                    for (int i = 0; i < t.blocks().size(); i++) o.add(i);
                    Collections.shuffle(o, random);
                    return o;
                });
                int step = s.progress.getOrDefault(t.id(), 0);
                if (order.get(step) == index) {
                    s.progress.put(t.id(), ++step);
                    Msg.sound(p, "block.note_block.pling", 0.8f + step * 0.2f);
                } else {
                    s.progress.put(t.id(), 0);
                    Msg.sound(p, "block.note_block.bass", 0.6f);
                }
                Msg.send(p, "Button order: " + String.join(" > ", order.stream().map(i -> "#" + (i + 1)).toList())
                        + " (" + s.progress.get(t.id()) + " done)");
                if (s.progress.get(t.id()) >= order.size()) complete(p, s, t);
            }
            case PUZZLE -> {
                Menu menu = new Menu(t);
                menu.inventory = Bukkit.createInventory(menu, 27, Msg.purple("Click 1 to 9 in order"));
                List<Integer> slots = new ArrayList<>(List.of(3, 4, 5, 12, 13, 14, 21, 22, 23));
                Collections.shuffle(slots, random);
                for (int n = 1; n <= 9; n++) {
                    ItemStack pane = named(Material.PURPLE_STAINED_GLASS_PANE, String.valueOf(n));
                    pane.setAmount(n);
                    menu.inventory.setItem(slots.get(n - 1), pane);
                }
                p.openInventory(menu.inventory);
            }
            case STATION -> {
                if (s.station == t) return;
                s.station = t;
                s.stationLeft = t.amount();
                Msg.send(p, "Stay close for " + t.amount() + " seconds.");
            }
        }
    }

    void clickMenu(Player p, Menu menu, int slot) {
        if (menu.task == null) { vote(p, menu, slot); return; }
        Seat s = seat(p);
        if (phase != Phase.PLAYING || s == null || !s.todo.contains(menu.task)) return;
        ItemStack item = menu.inventory.getItem(slot);
        if (item == null || item.getType() != Material.PURPLE_STAINED_GLASS_PANE) return;
        if (item.getAmount() != menu.next) { Msg.sound(p, "block.note_block.bass", 0.6f); return; }
        item.setType(Material.LIME_STAINED_GLASS_PANE);
        menu.inventory.setItem(slot, item);
        Msg.sound(p, "block.note_block.pling", 1f);
        if (menu.next++ == 9) {
            p.closeInventory();
            complete(p, s, menu.task);
        }
    }

    private void tickStation(Player p) {
        Seat s = seat(p);
        if (s == null || s.station == null) return;
        Location at = s.station.blocks().get(0).clone().add(0.5, 0.5, 0.5);
        if (p.getWorld() != at.getWorld() || p.getLocation().distanceSquared(at) > 9) {
            s.station = null;
            Msg.send(p, "Task interrupted.");
        } else if (--s.stationLeft <= 0) {
            complete(p, s, s.station);
            s.station = null;
        }
    }

    private void complete(Player p, Seat s, Settings.Task t) {
        if (!s.todo.remove(t)) return;
        s.done++;
        s.progress.remove(t.id());
        Msg.send(p, "Task complete: " + t.name());
        Msg.sound(p, "entity.experience_orb.pickup", 1f);
        hud(p);
        checkWin();
    }

    // ---------------------------------------------------------------- display

    private void hud(Player p) {
        Seat s = seat(p);
        if (s == null) return;
        Scoreboard board = boards.computeIfAbsent(p.getUniqueId(), id -> Bukkit.getScoreboardManager().getNewScoreboard());
        Objective old = board.getObjective("mk");
        if (old != null) old.unregister();
        Objective o = board.registerNewObjective("mk", Criteria.DUMMY, Msg.purple("Static SMP"));
        o.setDisplaySlot(DisplaySlot.SIDEBAR);
        o.numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat.blank());
        int[] t = taskTotals();
        List<String> lines = new ArrayList<>();
        lines.add("Mystery Killer");
        lines.add("Round: " + round + "/" + ROUNDS);
        lines.add("Role: " + (s.killer ? "Mystery Killer" : "Crewmate") + (s.alive ? "" : " (ghost)"));
        lines.add("Remaining: " + knownAlive);
        lines.add("Your tasks: " + (s.killer ? "-" : s.done + "/" + s.total));
        lines.add("All tasks: " + t[0] + "/" + t[1]);
        for (Settings.Task task : s.todo) lines.add("> " + task.name());
        for (int i = 0; i < lines.size() && i < 15; i++) {
            var score = o.getScore("line" + i);
            score.customName(Msg.gold(lines.get(i)));
            score.setScore(lines.size() - i);
        }
        if (p.getScoreboard() != board) p.setScoreboard(board);
        if (phase == Phase.PLAYING && s.station != null) {
            p.sendActionBar(Msg.gold(s.station.name() + ": " + s.stationLeft + "s"));
        } else if (phase == Phase.PLAYING && s.killer && s.alive) {
            long wait = Math.max(0, (s.killReady - System.currentTimeMillis() + 999) / 1000);
            p.sendActionBar(Msg.purple(wait == 0 ? "Mystery Mark ready" : "Mystery Mark: " + wait + "s"));
        } else if (phase == Phase.PLAYING) {
            p.sendActionBar(Msg.gold("Tasks: " + s.done + "/" + s.total + "  |  Team: " + t[0] + "/" + t[1]));
        }
    }

    // ---------------------------------------------------------------- items

    private static ItemStack named(Material m, String name) {
        ItemStack item = new ItemStack(m);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Msg.item(name));
        item.setItemMeta(meta);
        return item;
    }

    private static ItemStack head(PlayerProfile profile, String name) {
        ItemStack item = named(Material.PLAYER_HEAD, name);
        SkullMeta meta = (SkullMeta) item.getItemMeta();
        meta.setPlayerProfile(profile);
        item.setItemMeta(meta);
        return item;
    }
}
