package com.example.poker.domain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Freezeout. Levels change only between hands. Tournament stacks and separate AI-wallet entry/prize terms. */
public final class Tournament {
    public enum Format {
        MAIN(60_000, 8, new int[][] {
            {100,200},{200,300},{200,400},{300,500},{300,600},{400,800},{500,1000},{600,1200},
            {800,1600},{1000,2000},{1000,2500},{1500,3000},{2000,4000},{2500,5000},{3000,6000},
            {4000,8000},{5000,10000},{6000,12000},{8000,16000},{10000,20000},{15000,30000},
            {20000,40000},{30000,60000},{40000,80000},{60000,120000},{100000,200000},{200000,400000}
        }),
        MAIN_900(MAIN, new int[][] {
            {300000,600000},{400000,800000},{500000,1000000},{600000,1200000},{800000,1600000},
            {1000000,2000000},{1500000,3000000},{2000000,4000000},{3000000,6000000},
            {4000000,8000000},{6000000,12000000},{10000000,20000000},{20000000,40000000}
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
        Format(Format source, int[][] extra) {
            this(source.stack, source.interval, java.util.stream.Stream.concat(
                    java.util.Arrays.stream(source.levels), java.util.Arrays.stream(extra)).toArray(int[][]::new));
        }
        public int small(long hand) { return levels[index(hand)][0]; }
        public int big(long hand) { return levels[index(hand)][1]; }
        private int index(long hand) {
            return (int) Math.min(levels.length - 1, Math.max(0, hand - 1) / interval);
        }
    }

    public record Highlight(long hand, int pot, String result) {}
    public record Leader(int rank, String nickname, int chips) {}
    public record FieldView(int entrants, int tables, int rank, int average, boolean finalTable, List<Leader> leaders) {}
    public record View(Format format, int level, int interval, int remaining, int nextSmall, int nextBig,
                       int ante, int alive, Map<UUID,Integer> places, UUID champion, List<Highlight> highlights,
                       FieldView field, boolean paused, boolean fastForward, int entryFee, Integer reward, List<PrizeBand> prizes) {}
    public record PrizeBand(int first, int last, int reward) {}
    private Format format;
    private final Map<UUID,Integer> places = new HashMap<>();
    private final List<Highlight> highlights = new ArrayList<>();
    private UUID champion;
    private TournamentField field;
    private boolean paused;
    private boolean fastForward;
    // Absent in legacy checkpoints: existing races remain free and award no wallet coins.
    private UUID walletAccount;
    private UUID walletPlayer;
    private int entryFee;
    private int entrants;
    private Integer reward;

    void configureWallet(UUID account, UUID player, int fee, int seats) {
        if (walletAccount != null) throw new IllegalStateException("锦标赛报名费已锁定");
        walletAccount = java.util.Objects.requireNonNull(account);
        walletPlayer = java.util.Objects.requireNonNull(player);
        if (fee <= 0) throw new IllegalArgumentException("报名费必须为正数");
        entryFee = fee;
        entrants = multi() ? 900 : seats;
    }
    UUID walletAccount() { return walletAccount; }
    int entryFee() { return entryFee; }
    Integer reward() { return reward; }

    // Gross virtual prizes; entry fee is deducted separately.
    public static List<PrizeBand> prizes(int fee, int entrants) {
        if (fee <= 0) return List.of();
        if (entrants == 900) return List.of(
                new PrizeBand(1, 1, fee * 50), new PrizeBand(2, 2, fee * 30),
                new PrizeBand(3, 3, fee * 20), new PrizeBand(4, 9, fee * 10),
                new PrizeBand(10, 45, fee * 4), new PrizeBand(46, 135, fee + fee / 2));
        int pool = Math.toIntExact((long)fee * entrants);
        if (entrants <= 2) return List.of(new PrizeBand(1, 1, pool));
        if (entrants <= 5) {
            int first = (int)(pool * 65L / 100);
            return List.of(new PrizeBand(1, 1, first), new PrizeBand(2, 2, pool - first));
        }
        int first = (int)(pool * 50L / 100), second = (int)(pool * 30L / 100);
        return List.of(new PrizeBand(1, 1, first), new PrizeBand(2, 2, second),
                new PrizeBand(3, 3, pool - first - second));
    }


    void openField() { field = TournamentField.create(); }
    boolean multi() { return field != null; }
    boolean paused() { return paused; }
    void pause(boolean value) { paused = value; }
    boolean fastForward() { return fastForward; }
    void fold() { fastForward = multi() && field.size() > 0; }

    void prepare(List<PlayerState> players) {
        fastForward = false;
        if (!multi() || field.size() == 0) return;
        field.balance(players);
        places.keySet().removeIf(id -> players.stream().noneMatch(p -> p.id().equals(id)));
    }

    private Tournament() {} // checkpoint
    Tournament(Format format) { this.format = format; }
    Format format() { return format; }
    boolean finished() { return champion != null; }

    void finish(List<PlayerState> players, Map<UUID,Integer> starting, PokerTable.HandReview review) {
        List<PlayerState> alive = players.stream().filter(p -> p.chips() > 0).toList();
        List<PlayerState> out = players.stream().filter(p -> p.chips() == 0 && starting.get(p.id()) > 0).toList();
        List<Integer> otherBusts = multi() ? field.advance(review.handNumber()) : List.of();
        int remaining = alive.size() + (multi() ? field.size() : 0);
        // Simultaneous busts: larger starting stack ranks higher, equal stacks tie.
        for (var p : out) {
            int ahead = (int) out.stream().filter(q -> starting.get(q.id()) > starting.get(p.id())).count();
            ahead += (int) otherBusts.stream().filter(stack -> stack > starting.get(p.id())).count();
            places.put(p.id(), remaining + ahead + 1);
        }
        if (remaining == 1) {
            champion = alive.get(0).id();
            places.put(champion, 1);
        }
        if (walletAccount != null && reward == null && places.containsKey(walletPlayer)) {
            int place = places.get(walletPlayer);
            reward = prizes(entryFee, entrants).stream()
                    .filter(band -> place >= band.first() && place <= band.last())
                    .mapToInt(PrizeBand::reward).findFirst().orElse(0);
        }
        highlights.add(new Highlight(review.handNumber(), review.pot(), review.result()));
        highlights.sort(java.util.Comparator.comparingInt(Highlight::pot).reversed());
        if (highlights.size() > 3) highlights.remove(3);
    }

    View view(long hand, List<PlayerState> players, boolean playing) {
        return view(hand, players.size(), multi() ? field.standings(players, playing) : null);
    }

    View view(long hand, int seats) { return view(hand, seats, null); }

    private View view(long hand, int seats, FieldView standings) {
        int level = format.index(hand) + 1;
        long next = (long) level * format.interval + 1;
        int remaining = finished() || level == format.levels.length ? -1 : (int) (next - hand - 1);
        return new View(format, level, format.interval, remaining, format.small(next), format.big(next),
                format.big(hand), finished() ? 1 : seats - places.size() + (multi() ? field.size() : 0),
                Map.copyOf(places), champion, List.copyOf(highlights), standings, paused, fastForward,
                entryFee, reward, prizes(entryFee, entrants));
    }
}
