package com.example.poker.domain;

import com.example.poker.dto.TableViews;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.UUID;

import static com.example.poker.domain.ActionType.*;
import static org.assertj.core.api.Assertions.*;

class RunTwiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.ofEpochMilli(10_000), ZoneOffset.UTC);
    private PokerTable table;

    private void seat(int blind, String cards, int... stacks) {
        table = new PokerTable(UUID.randomUUID(), "朋友", 6, 5000, 1, 5000, 5000, blind / 2, blind,
                true, 10, 1, () -> cards.isEmpty() ? new Deck() : new Deck(Arrays.stream(cards.split(" "))
                .map(c -> new Card(Rank.values()["23456789TJQKA".indexOf(c.charAt(0))],
                        Suit.values()["cdhs".indexOf(c.charAt(1))])).toList()), CLOCK);
        table.configureRunTwice(true);
        for (int i = 0; i < stacks.length; i++) table.join("P" + i, stacks[i]);
        table.start(id(0));
    }
    private UUID id(int i) { return table.players().get(i).id(); }
    private void act(ActionType... actions) {
        for (var action : actions) table.act(table.currentPlayer().id(), action, null);
    }
    private PokerTable.HandReview agree(int count) {
        for (int i = 0; i < count; i++) assertThat(table.vote(id(i), 1, true)).isTrue();
        assertThat(table.phase()).isEqualTo(GamePhase.SHOWDOWN);
        return table.lastHandFor(id(0));
    }

    @Test void strictlyAboveSixtyDynamicBlindsAfterRefundAndOnlyOnceBettingCloses() {
        seat(20, "", 3000, 600);
        act(ALL_IN, CALL);
        assertThat(table.phase()).isEqualTo(GamePhase.SHOWDOWN);
        seat(40, "", 1200, 1200);
        act(ALL_IN, CALL);
        assertThat(table.phase()).isEqualTo(GamePhase.SHOWDOWN);
        seat(20, "", 2000, 2000, 2000);
        act(ALL_IN);
        assertThat(table.voteView(id(0))).isNull();
        act(FOLD, CALL);
        assertThat(table.voteView(id(0))).isEqualTo(new PokerTable.VoteView(15000, 4010, 0, 2, true));
        assertThat(table.voteView(id(1))).isNull();
        assertThat(table.currentPlayer()).isNull();
        assertThat(table.communityCards()).isEmpty();
        assertThat(TableViews.TableView.from(table, id(0)).players().get(2).cards()).containsOnly("??");
        assertThatThrownBy(() -> table.vote(id(1), 1, true)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> table.vote(id(0), 0, true)).isInstanceOf(IllegalStateException.class);
        table.vote(id(0), 1, true);
        assertThat(table.vote(id(0), 1, false)).isFalse();
        assertThat(table.voteView(id(0)).canVote()).isFalse();
        assertThat(table.voteView(id(2)).agreed()).isOne();
        table.vote(id(2), 1, false);
        assertThat(table.lastHandFor(id(0)).boards()).isEmpty();
        assertThat(table.vote(id(2), 1, true)).isFalse();
    }

    @Test void justOneChipOverTheLimitIncludesFoldedMoneyWithoutCreatingAnotherPool() {
        table = new PokerTable(UUID.randomUUID(), "朋友", 3, 600, 1, 20);
        table.configureRunTwice(true);
        for (int i = 0; i < 3; i++) table.join("P" + i);
        table.start(id(0));
        act(ALL_IN, FOLD, CALL);
        assertThat(table.voteView(id(0)).pot()).isEqualTo(1201);
        table.vote(id(0), 1, true);
        table.vote(id(2), 1, true);
        var awards = table.lastHandFor(id(0)).awards();
        assertThat(awards).allMatch(a -> a.pool() == 0);
        assertThat(awards.stream().filter(a -> a.run() == 1).mapToInt(PokerTable.PotAward::amount).sum()).isEqualTo(601);
        assertThat(awards.stream().filter(a -> a.run() == 2).mapToInt(PokerTable.PotAward::amount).sum()).isEqualTo(600);
    }

    @Test void splittingBothRunsCountsAsOneTiedHand() {
        seat(20, "As Ks Ah Kh 7c 2c 3d 4h 7d 8c 7h 9d 5c Kc 2d 6h 8d Tc 9h 3h", 1000, 1000);
        act(ALL_IN, CALL);
        agree(2);
        assertThat(table.handResult(id(0))).isEqualTo("TIE");
        assertThat(table.handResult(id(1))).isEqualTo("TIE");
        assertThat(table.players()).allSatisfy(p -> {
            assertThat(p.form().stats().played()).isOne();
            assertThat(p.form().stats().wins()).isZero();
            assertThat(p.form().stats().streak()).isZero();
        });
        assertThat(table.squidMarkersRemaining()).isEqualTo(10);
    }

    @Test void timeoutAndRiverUseSingleBoard() {
        seat(20, "", 800, 800);
        act(ALL_IN, CALL);
        table.vote(id(1), 1, true);
        assertThat(table.expireTurn(Instant.ofEpochMilli(14999))).isFalse();
        assertThat(table.expireTurn(Instant.ofEpochMilli(15000))).isTrue();
        assertThat(table.expireTurn(Instant.ofEpochMilli(15001))).isFalse();
        assertThat(table.lastHandFor(id(0)).boards()).isEmpty();
        seat(20, "", 800, 800);
        act(CALL, CHECK, CHECK, CHECK, CHECK, CHECK, ALL_IN, CALL);
        assertThat(table.lastHandFor(id(0)).boards()).isEmpty();
    }

    @Test void twoBoardsSplitEveryPoolOnceAndOddChipDoesNotBreakSquidTie() {
        seat(20, "As Ks Qs Ah Kh Qh 7c 2c 3d 4h 7d 8c 7h 9d 5c Qc 2d 6h 8d Tc 9h 3h",
                1001, 3000, 4000);
        act(ALL_IN, ALL_IN, ALL_IN);
        assertThat(table.voteView(id(0)).pot()).isEqualTo(7001);
        var hand = agree(3);
        assertThat(hand.pot()).isEqualTo(7001);
        assertThat(hand.boards()).hasSize(2);
        assertThat(hand.boards().stream().flatMap(java.util.Collection::stream)).hasSize(10).doesNotHaveDuplicates();
        assertThat(hand.awards().stream().filter(a -> a.run() == 1).mapToInt(PokerTable.PotAward::amount).sum()).isEqualTo(3501);
        assertThat(hand.awards().stream().filter(PokerTable.PotAward::refund).mapToInt(PokerTable.PotAward::amount).sum()).isEqualTo(1000);
        assertThat(table.players()).extracting(PlayerState::chips).containsExactly(1502, 1999, 4500);
        assertThat(table.squidMarkersRemaining()).isEqualTo(10);
    }

    @Test void sharedTurnWithOneWinAndOneTieGrantsExactlyOneMarker() {
        seat(20, "As Ks Ah Kh 7c 2c 3d 4h 7d 5s 7h 9d 8d 6c", 1000, 1000);
        act(CALL, CHECK, CHECK, CHECK, ALL_IN, CALL);
        assertThat(table.communityCards()).hasSize(4);
        var hand = agree(2);
        assertThat(hand.runoutFrom()).isEqualTo(4);
        assertThat(hand.boards().get(0).subList(0,4)).isEqualTo(hand.boards().get(1).subList(0,4));
        assertThat(table.players()).extracting(PlayerState::chips).containsExactly(1500, 500);
        assertThat(table.players()).extracting(PlayerState::squidMarkers).containsExactly(1, 0);
    }

    @Test void flopSharedAndRoomOptionRespected() {
        seat(20, "", 601, 601);
        act(CALL, CHECK, ALL_IN, CALL);
        var hand = agree(2);
        assertThat(hand.boards().get(0).subList(0,3)).isEqualTo(hand.boards().get(1).subList(0,3));
        assertThat(hand.boards().get(0).subList(3,5)).doesNotContainAnyElementsOf(hand.boards().get(1));
        seat(20, "", 1000, 1000);
        table.configureRunTwice(false);
        act(ALL_IN, CALL);
        assertThat(table.lastHandFor(id(0)).boards()).isEmpty();
        var ai = new PokerTable(UUID.randomUUID(), "AI", 6, 2000, 10, 20, true);
        ai.configureRunTwice(true);
        assertThat(ai.runTwice()).isFalse();
    }
}
