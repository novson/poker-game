package com.example.poker.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Only the user's table is registered in TableService. Other tables advance one hand
 * per completed local hand. Persist stacks in button order, never their cards/decks.
 */
final class TournamentField {
    static final int ENTRIES = 900;
    static final int SEATS = 9;
    record Entry(UUID id, String nickname, int chips) {
        Entry(PlayerState p) { this(p.id(), p.nickname(), p.chips()); }
        PlayerState sit(int seat) { return new PlayerState(id, UUID.randomUUID(), nickname, seat, chips, true); }
    }

    private final List<List<Entry>> others = new ArrayList<>();

    private TournamentField() {} // checkpoint

    static TournamentField create() {
        var field = new TournamentField();
        for (int i = SEATS; i < ENTRIES; i += SEATS) {
            var group = new ArrayList<Entry>();
            for (int j = 1; j <= SEATS; j++) {
                group.add(new Entry(UUID.randomUUID(), "AI·" + (i+j), Tournament.Format.MAIN_900.stack));
            }
            field.others.add(group);
        }
        return field;
    }

    int size() { return others.stream().mapToInt(List::size).sum(); }

    // Simulate using the same deal, betting, ante, side pots and showdown as the live table.
    // Only the decision model differs: avoid hundreds of equity simulations per action.
    List<Integer> advance(long hand) {
        List<Integer> busted = new ArrayList<>();
        for (var group : others) {
            var table = PokerTable.backgroundHand(group, hand);
            var random = ThreadLocalRandom.current();
            while (table.currentPlayer() != null) {
                var actor = table.currentPlayer();
                int call = table.callAmount(actor.id());
                int blind = table.bigBlind();
                boolean pre = table.phase() == GamePhase.PRE_FLOP;
                double strength = strength(actor.holeCards(), table.communityCards());
                double confidence = strength + random.nextDouble(-.17, .17);
                int limit = actor.chips() + actor.streetBet();
                boolean unopened = table.currentBet() <= (pre ? blind : 0);
                if (unopened && actor.raiseAllowed() && limit > table.currentBet()
                        && (confidence > .76 || random.nextDouble() < .035)) {
                    int target = Math.max(table.minimumRaiseTo(), pre ? 3 * blind : table.pot() / 2);
                    if (limit <= Math.max(target, 8 * blind)) table.act(actor.id(), ActionType.ALL_IN, null);
                    else table.act(actor.id(), ActionType.RAISE, target);
                } else if (call == 0) table.act(actor.id(), ActionType.CHECK, null);
                else {
                    double risk = Math.min(call, actor.chips()) / (double) actor.chips();
                    double threshold = (pre ? .57 : .40) + .24 * risk + (call > blind ? .07 : 0);
                    table.act(actor.id(), confidence >= threshold ? ActionType.CALL : ActionType.FOLD, null);
                }
            }
            var survivors = new ArrayList<Entry>();
            for (var p : table.players()) {
                if (p.chips() == 0) busted.add(group.get(p.seat()).chips());
                else survivors.add(new Entry(p));
            }
            // Seat zero held the button. Pass it clockwise to the next survivor.
            if (table.players().get(0).chips() > 0) Collections.rotate(survivors, -1);
            group.clear();
            group.addAll(survivors);
        }
        return busted;
    }

    private static double strength(List<Card> hole, List<Card> board) {
        int a = hole.get(0).rank().value(), b = hole.get(1).rank().value();
        if (board.isEmpty()) {
            return (Math.max(a,b) * 2 + Math.min(a,b)) / 50.0
                    + (a == b ? .37 : Math.abs(a-b) <= 2 ? .065 : 0)
                    + (hole.get(0).suit() == hole.get(1).suit() ? .06 : 0);
        }
        var cards = new ArrayList<>(hole);
        cards.addAll(board);
        var value = HandEvaluator.bestOf(cards);
        return switch (value.category()) {
            case HIGH_CARD -> Math.max(a,b) / 34.0;
            case ONE_PAIR -> .39 + value.kickers().get(0) / 40.0;
            case TWO_PAIR -> .79;
            default -> .97;
        };
    }

    // Move only excess players. Keep the just-completed hand intact until the next deal.
    void balance(List<PlayerState> local) {
        local.removeIf(p -> p.ai() && p.chips() == 0);
        // An eliminated owner retains their session as a spectator, outside the nine seats.
        local.stream().filter(p -> !p.ai() && p.chips() == 0).forEach(p -> p.moveToSeat(SEATS));
        int seated = (int) local.stream().filter(p -> p.chips() > 0).count();
        int alive = size() + seated;
        int count = (alive + SEATS - 1) / SEATS;
        int base = alive / count, extra = alive % count;
        int target = base + (extra > 0 ? 1 : 0);
        var moves = new ArrayList<Entry>();
        while (others.size() >= count) moves.addAll(others.remove(others.size()-1));
        for (int i = 0; i < others.size(); i++) {
            var group = others.get(i);
            int needed = base + (i + 1 < extra ? 1 : 0);
            while (group.size() > needed) moves.add(group.remove(group.size()-1));
        }
        for (int i = local.size()-1; seated > target; i--) {
            if (!local.get(i).ai()) continue;
            moves.add(new Entry(local.remove(i)));
            seated--;
        }
        Collections.shuffle(moves);
        for (int i = 0; i < others.size(); i++) {
            var group = others.get(i);
            int needed = base + (i + 1 < extra ? 1 : 0);
            while (group.size() < needed) group.add(moves.remove(moves.size()-1));
        }
        boolean[] occupied = new boolean[SEATS+1];
        local.forEach(p -> occupied[p.seat()] = true);
        for (int i = 0; i < SEATS && !moves.isEmpty(); i++) {
            if (!occupied[i]) local.add(moves.remove(moves.size()-1).sit(i));
        }
        local.sort(Comparator.comparingInt(PlayerState::seat));
    }

    Tournament.FieldView standings(List<PlayerState> local, boolean playing) {
        var entries = new ArrayList<Entry>();
        for (var group : others) entries.addAll(group);
        UUID viewer = null;
        for (var p : local) {
            if (!p.ai()) viewer = p.id();
            int stack = p.chips() + (playing ? p.handBet() + p.ante() : 0);
            if (stack > 0) entries.add(new Entry(p.id(), p.nickname(), stack));
        }
        if (entries.stream().mapToInt(Entry::chips).sum() != ENTRIES * Tournament.Format.MAIN_900.stack)
            throw new IllegalStateException("全场筹码总数异常");
        entries.sort(Comparator.comparingInt(Entry::chips).reversed());
        int rank = 0, previous = -1, mine = 0;
        var leaders = new ArrayList<Tournament.Leader>();
        for (int i = 0; i < entries.size(); i++) {
            var p = entries.get(i);
            if (p.chips() != previous) rank = i + 1;
            previous = p.chips();
            if (p.id().equals(viewer)) mine = rank;
            if (i < SEATS) leaders.add(new Tournament.Leader(rank, p.nickname(), p.chips()));
        }
        int alive = entries.size();
        return new Tournament.FieldView(ENTRIES, (alive+SEATS-1)/SEATS, mine,
                ENTRIES * Tournament.Format.MAIN_900.stack / alive, alive <= SEATS, List.copyOf(leaders));
    }
}
