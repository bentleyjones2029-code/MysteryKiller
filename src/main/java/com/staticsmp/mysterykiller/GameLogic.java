package com.staticsmp.mysterykiller;

import java.util.*;

/** Pure game rules with no server dependency. */
public final class GameLogic {
    public enum Winner { NONE, CREW, KILLER }

    private GameLogic() {}

    /** rules maps minimum player count to number of killers. Crew always starts in the majority. */
    public static int killerCount(int players, NavigableMap<Integer, Integer> rules) {
        Map.Entry<Integer, Integer> e = rules.floorEntry(players);
        int wanted = e == null ? 1 : e.getValue();
        return Math.max(1, Math.min(wanted, Math.max(1, (players - 1) / 2)));
    }

    public static Winner winner(int aliveKillers, int aliveCrew, int tasksDone, int tasksTotal) {
        if (aliveKillers == 0) return Winner.CREW;
        if (tasksTotal > 0 && tasksDone >= tasksTotal) return Winner.CREW;
        if (aliveKillers >= aliveCrew) return Winner.KILLER;
        return Winner.NONE;
    }

    /** A null target is a skip. Returns null on a tie or when skip leads. */
    public static <T> T tally(Map<T, T> votes) {
        Map<T, Integer> counts = new HashMap<>();
        for (T target : votes.values()) counts.merge(target, 1, Integer::sum);
        T best = null;
        int top = 0;
        boolean tie = false;
        for (Map.Entry<T, Integer> e : counts.entrySet()) {
            if (e.getValue() > top) { top = e.getValue(); best = e.getKey(); tie = false; }
            else if (e.getValue() == top) tie = true;
        }
        return tie ? null : best;
    }
}
