package com.example.poker.domain;

import com.example.poker.dto.TableViews;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PokerTableTest {
    @Test
    void headsUpButtonAndBlindsRotateTogether() {
        var table = new PokerTable(UUID.randomUUID(), "Friends", 6, 2000, 10, 20);
        var a = table.join("TEST_ABCD1234_01");
        var b = table.join("TEST_ABCD1234_02");
        table.start(a.id());
        assertThat(table.isButton(a)).isTrue();
        assertThat(table.isSmallBlind(a.id())).isTrue();
        assertThat(table.isBigBlind(b.id())).isTrue();
        table.act(a.id(), ActionType.FOLD, null);
        table.start(a.id());
        assertThat(table.isButton(b)).isTrue();
        assertThat(table.isSmallBlind(b.id())).isTrue();
        assertThat(table.isBigBlind(a.id())).isTrue();
    }

    @Test
    void onlyRevealsAnOptedInBotAfterItsUncalledRaiseWins() {
        for (boolean optIn : new boolean[]{true, false}) {
            var table = new PokerTable(UUID.randomUUID(), "AI", 2, 2000, 10, 20, true);
            var human = table.join("Alice");
            var ai = table.joinAi("AI·小河");
            table.start(human.id());
            table.act(human.id(), ActionType.CALL, null);
            table.actAi(ai.id(), ActionType.RAISE, 60, optIn);
            assertThat(table.revealed(ai.id())).isFalse();
            table.act(human.id(), ActionType.FOLD, null);
            assertThat(table.revealed(ai.id())).isEqualTo(optIn);
            assertThat(table.revealed(human.id())).isFalse();
        }
    }

    @Test
    void derivesCurrentHandOnlyForTheViewerAfterTheFlop() {
        PokerTable table = new PokerTable(UUID.randomUUID(), "测试桌", 6, 2000, 10, 20);
        var alice = table.join("Alice");
        var bob = table.join("Bob");
        table.start(alice.id());
        assertThat(TableViews.TableView.from(table, alice.id()).myHandCategory()).isNull();
        table.act(alice.id(), ActionType.CALL, null);
        table.act(bob.id(), ActionType.CHECK, null);
        var cards = new java.util.ArrayList<>(alice.holeCards());
        cards.addAll(table.communityCards());
        var view = TableViews.TableView.from(table, alice.id());
        assertThat(view.myHandCategory()).isEqualTo(HandEvaluator.bestOf(cards).category().label());
        assertThat(view.players().get(1).cards()).containsExactly("??", "??");
        assertThat(TableViews.TableView.from(table, table.join("Late").id()).myHandCategory()).isNull();
    }

    @Test
    void sharesOnlyCompletedPublicEventsWithParticipantsUntilNextResult() {
        PokerTable table = new PokerTable(UUID.randomUUID(), "测试桌", 6, 2000, 10, 20);
        var alice = table.join("Alice");
        var bob = table.join("Bob");
        table.start(alice.id());
        var late = table.join("Late");
        assertThat(table.lastHandFor(alice.id())).isNull();
        table.expireTurn(java.time.Instant.ofEpochMilli(table.actionDeadlineEpochMillis()));
        var review = table.lastHandFor(bob.id());
        assertThat(review.events()).extracting("text").containsExactly(
                "Alice 小盲 10", "Bob 大盲 20", "超时自动 · Alice 弃牌");
        assertThat(table.lastHandFor(late.id())).isNull();
        table.start(alice.id());
        assertThat(table.lastHandFor(alice.id())).isEqualTo(review);
        while (table.currentPlayer() != null) table.act(table.currentPlayer().id(), ActionType.FOLD, null);
        assertThat(table.lastHandFor(late.id()).handNumber()).isEqualTo(2);
    }

    @Test
    void shortStackCannotCountUnreachableChipsInCallOdds() {
        PokerTable table = new PokerTable(UUID.randomUUID(), "测试桌", 6, 2000, 10, 20);
        var button = table.join("Button");
        var small = table.join("Small", 100);
        var big = table.join("Big");
        table.start(button.id());
        table.act(button.id(), ActionType.RAISE, 500);
        assertThat(table.contestablePot(small.id())).isEqualTo(130);
        assertThat(table.contestablePot(big.id())).isEqualTo(530);
        assertThat(table.pots()).containsExactly(530);
        table.act(small.id(), ActionType.ALL_IN, null);
        assertThat(table.pots()).containsExactly(620);
        table.act(big.id(), ActionType.CALL, null);
        assertThat(table.pots()).containsExactly(300, 800);
    }

    @Test
    void startsHeadsUpHandAndPostsBlinds() {
        PokerTable table = new PokerTable(UUID.randomUUID(), "测试桌", 6, 2_000, 10, 20);
        PlayerState alice = table.join("Alice");
        table.join("Bob");
        table.start(alice.id());
        assertThat(table.phase()).isEqualTo(GamePhase.PRE_FLOP);
        assertThat(table.pot()).isEqualTo(30);
        assertThat(table.pots()).containsExactly(30);
        assertThat(table.players()).allMatch(player -> player.holeCards().size() == 2);
        assertThat(table.currentTurnSeat()).isEqualTo(table.dealerSeat());
        assertThat(table.actionDeadlineEpochMillis()).isGreaterThan(System.currentTimeMillis());
        assertThat(table.actionTimeSeconds()).isEqualTo(25);
    }

    @Test
    void rejectsActionFromWrongPlayer() {
        PokerTable table = new PokerTable(UUID.randomUUID(), "测试桌", 6, 2_000, 10, 20);
        PlayerState alice = table.join("Alice");
        PlayerState bob = table.join("Bob");
        table.start(alice.id());
        UUID wrongPlayer = table.currentTurnSeat() == alice.seat() ? bob.id() : alice.id();
        assertThatThrownBy(() -> table.act(wrongPlayer, ActionType.FOLD, null))
                .hasMessageContaining("还没轮到");
    }

    @Test
    void foldingAwardsTheCurrentPot() {
        PokerTable table = new PokerTable(UUID.randomUUID(), "测试桌", 6, 2_000, 10, 20);
        PlayerState alice = table.join("Alice");
        PlayerState bob = table.join("Bob");
        table.start(alice.id());
        table.act(alice.id(), ActionType.FOLD, null);
        assertThat(table.phase()).isEqualTo(GamePhase.SHOWDOWN);
        assertThat(table.pot()).isZero();
        assertThat(bob.chips()).isEqualTo(2_010);
        assertThat(table.actionDeadlineEpochMillis()).isZero();
        assertThat(table.showdownWinner(bob.id())).isTrue();
    }
}
