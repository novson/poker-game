package com.example.poker.domain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Single-table freezeout. Levels change only between hands. No wallet transactions. */
public final class Tournament {
    public enum Format {
        MAIN(60_000, 8, new int[][] {
            {100,200},{200,300},{200,400},{300,500},{300,600},{400,800},{500,1000},{600,1200},
            {800,1600},{1000,2000},{1000,2500},{1500,3000},{2000,4000},{2500,5000},{3000,6000},
            {4000,8000},{5000,10000},{6000,12000},{8000,16000},{10000,20000},{15000,30000},
            {20000,40000},{30000,60000},{40000,80000},{60000,120000},{100000,200000},{200000,400000}
        }),
        TURBO(3000, 4, new int[][] {
            {15,30},{25,50},{50,100},{75,150},{100,200},{150,300},{200,400},{300,600},
            {400,800},{600,1200},{800,1600},{1000,2000},{1500,3000},{3000,6000},{6000,12000},{12000,24000}
        });

        public final int stack;
        private final int interval;
        private final int[][] levels;
        Format(int stack, int interval, int[][] levels) {
            this.stack = stack;
            this.interval = interval;
            this.levels = levels;
        }
        public int small(long hand) { return levels[index(hand)][0]; }
        public int big(long hand) { return levels[index(hand)][1]; }
        private int index(long hand) {
            return (int) Math.min(levels.length - 1, Math.max(0, hand - 1) / interval);
        }
    }

    public record Highlight(long hand, int pot, String result) {}
    public record View(Format format, int level, int interval, int remaining, int nextSmall, int nextBig,
                       int ante, int alive, Map<UUID,Integer> places, UUID champion, List<Highlight> highlights) {}
    private Format format;
    private final Map<UUID,Integer> places = new HashMap<>();
    private final List<Highlight> highlights = new ArrayList<>();
    private UUID champion;

    private Tournament() {} // checkpoint
    Tournament(Format format) { this.format = format; }
    Format format() { return format; }
    boolean finished() { return champion != null; }

    void finish(List<PlayerState> players, Map<UUID,Integer> starting, PokerTable.HandReview review) {
        List<PlayerState> alive = players.stream().filter(p -> p.chips() > 0).toList();
        List<PlayerState> out = players.stream().filter(p -> p.chips() == 0 && starting.get(p.id()) > 0).toList();
        // Simultaneous busts: larger starting stack ranks higher, equal stacks tie.
        for (var p : out) {
            int ahead = (int) out.stream().filter(q -> starting.get(q.id()) > starting.get(p.id())).count();
            places.put(p.id(), alive.size() + ahead + 1);
        }
        if (alive.size() == 1) {
            champion = alive.get(0).id();
            places.put(champion, 1);
        }
        highlights.add(new Highlight(review.handNumber(), review.pot(), review.result()));
        highlights.sort(java.util.Comparator.comparingInt(Highlight::pot).reversed());
        if (highlights.size() > 3) highlights.remove(3);
    }

    View view(long hand, int seats) {
        int level = format.index(hand) + 1;
        long next = (long) level * format.interval + 1;
        int remaining = finished() || level == format.levels.length ? -1 : (int) (next - hand - 1);
        return new View(format, level, format.interval, remaining, format.small(next), format.big(next),
                format.big(hand), finished() ? 1 : seats - places.size(), Map.copyOf(places), champion, List.copyOf(highlights));
    }
}
