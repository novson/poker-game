package com.example.poker.domain;

import java.util.ArrayList;
import java.util.List;

/** Per-seat, per-table memory. Only completed hands and public actions count. */
public final class TableForm {
    private int played, wins, streak, bestPot, peak, losses;
    private boolean raised;
    private final List<Round> recent = new ArrayList<>();
    private record Round(boolean raised, boolean folded, boolean shoved) {}
    public record Stats(int played, int wins, int streak, int bestPot, int peak, String title,
                        int sample, int raises, int folds, int shoves, int losses) {}

    // Friend-table totals are independent of the rolling 12-hand AI sample.
    private int rivers, sevenTwos, bombs, steals, allIns, squids, bestGain;
    private boolean voluntaryAllIn;
    public record Honors(int rivers, int sevenTwos, int bombs, int steals, int allIns, int squids, int bestGain) {}

    public Honors honors() {
        return new Honors(rivers, sevenTwos, bombs, steals, allIns, squids, bestGain);
    }

    void markAllIn() { voluntaryAllIn = true; }
    void recordRiverWin() { rivers++; }
    void recordSevenTwo() { sevenTwos++; }
    void recordBombWin() { bombs++; }
    void recordSteal() { steals++; }
    void recordSquid() { squids++; }

    void finishFriendHand(int gain) {
        bestGain = Math.max(bestGain, gain);
        if (voluntaryAllIn) allIns++;
        voluntaryAllIn = false;
    }

    void raise() { raised = true; }

    void finish(boolean folded, boolean shoved, int collected, int start, int end) {
        played++;
        peak = Math.max(peak, Math.max(start, end));
        if (collected > 0) {
            losses = 0;
            wins++;
            streak++;
            bestPot = Math.max(bestPot, collected);
        } else {
            streak = 0;
            losses = end < start ? losses + 1 : 0;
        }
        recent.add(new Round(raised, folded, shoved));
        raised = false;
        if (recent.size() > 12) recent.remove(0);
    }

    public Stats stats() {
        int raises = 0, folds = 0, shoves = 0;
        for (Round r : recent) {
            if (r.raised()) raises++;
            if (r.folded()) folds++;
            if (r.shoved()) shoves++;
        }
        int n = recent.size();
        String title = streak >= 3 ? "连胜之星" : shoves >= 3 ? "全押先锋" :
                n >= 4 && raises * 2 >= n ? "加注达人" : n >= 5 && folds * 4 >= n * 3 ? "耐心猎手" :
                n >= 5 && wins * 2 >= played ? "稳中求胜" : "";
        return new Stats(played, wins, streak, bestPot, peak, title, n, raises, folds, shoves, losses);
    }
}
