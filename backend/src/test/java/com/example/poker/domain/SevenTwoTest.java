package com.example.poker.domain;

import com.example.poker.dto.TableViews;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.util.Arrays;
import java.util.UUID;

import static com.example.poker.domain.ActionType.*;
import static org.assertj.core.api.Assertions.*;

class SevenTwoTest {
    private PokerTable table;
    private PlayerState a, b;

    private void start(int bonus, int stack, String cards) {
        start(bonus, stack, cards, 10);
    }

    private void start(int bonus, int stack, String cards, int markers) {
        table = new PokerTable(UUID.randomUUID(), "朋友", 6, 5000, 1, 5000, 5000, 10, 20,
                true, markers, 1, () -> new Deck(Arrays.stream(cards.split(" "))
                .map(c -> new Card(Rank.values()["23456789TJQKA".indexOf(c.charAt(0))],
                        Suit.values()["cdhs".indexOf(c.charAt(1))])).toList()), Clock.systemUTC());
        table.configureSevenTwo(bonus);
        table.configureRunTwice(true);
        a = table.join("A", 1000);
        b = table.join("B", stack);
        table.start(a.id());
    }

    private PokerTable.SevenTwo bluff() {
        table.act(a.id(), ALL_IN, null);
        table.act(b.id(), FOLD, null);
        return table.lastHandFor(b.id()).sevenTwo();
    }

    @Test void bluffIsPublicPaidOnceOutsideThePotAndOnlyByDealtPlayers() {
        start(2, 1000, "7s Ac 2h Ad");
        var late = table.join("C", 1000);
        var bonus = bluff();
        assertThat(bonus.payments()).containsOnly(entry(b.id(), 40));
        assertThat(bonus.total()).isEqualTo(40);
        assertThat(a.chips()).isEqualTo(1060);
        assertThat(b.chips()).isEqualTo(940);
        assertThat(late.totalChips()).isEqualTo(1000);
        assertThat(table.handNet(a)).isEqualTo(60);
        assertThat(a.squidMarkers()).isOne();
        assertThat(TableViews.TableSummary.from(table).sevenTwoBB()).isEqualTo(2);
        var view = TableViews.TableView.from(table, b.id());
        assertThat(view.sevenTwoBB()).isEqualTo(2);
        assertThat(view.players().get(0).cards()).containsExactly("7♠", "2♥");
        assertThat(view.lastHand().awards()).extracting(PokerTable.PotAward::amount).containsExactly(1020);
    }

    @Test void noPrizeOrExposureForDisabledSuitedOrOtherCards() {
        for (var cards : new String[]{"2h Ac 7h Ad", "7s Ac 3h Ad", "2h Ac 7s Ad"}) {
            start(cards.endsWith("7s Ad") ? 0 : 2, 1000, cards);
            assertThat(bluff()).isNull();
            assertThat(table.revealed(a.id())).isFalse();
        }
    }

    @Test void shortPayerNeverUsesWalletOrGoesNegative() {
        start(3, 36, "2h Ac 7s Ad");
        assertThat(bluff().total()).isEqualTo(16);
        assertThat(b.totalChips()).isZero();
        assertThat(a.totalChips()).isEqualTo(1036);
    }

    @Test void splitBoardsDoNotGiveAPrizeEvenWhenSevenTwoWinsTheFirst() {
        start(2, 1000, "7s Ac 2h Ad 9s 7c 7h 2s 8c Kd 8d 3d 5c Qh Tc 6c 8h Js 4c 9d");
        table.act(a.id(), ALL_IN, null);
        table.act(b.id(), CALL, null);
        table.vote(a.id(), 1, true);
        table.vote(b.id(), 1, true);
        assertThat(table.lastHandFor(a.id()).sevenTwo()).isNull();
        assertThat(a.totalChips()).isEqualTo(1000);
        assertThat(b.totalChips()).isEqualTo(1000);
    }

    @Test void squidIsPaidFirstAndTopUpCannotPayTheBonusTwice() {
        start(2, 55, "7s Ac 2h Ad", 1);
        int gold = a.goldChips() + b.goldChips() + table.pot();
        table.planChips(b.id(), 1, PlayerState.PlanAction.TOP_UP, 1000);
        var transfer = bluff();
        assertThat(table.squidPenaltyPaid(b.id())).isEqualTo(20);
        assertThat(transfer.payments()).containsOnly(entry(b.id(), 15));
        assertThat(a.totalChips() + b.totalChips()).isEqualTo(1055);
        table.settleChipPlans();
        table.settleChipPlans();
        assertThat(b.chips()).isEqualTo(1000);
        assertThat(a.chips()).isEqualTo(1055);
        assertThat(a.goldChips() + b.goldChips()).isEqualTo(gold);
        assertThat(table.handNet(a) + table.handNet(b)).isZero();
    }

    @Test void bothRunsWonStillChargeOnceAndOnlyFromTheExistingStack() {
        start(2, 1500, "7s Ac 2h Ad 9s 7c 7h 2s 8c Kd 8d 3d 5c 7d 2c 6c 8h Js 4c 9d");
        table.act(a.id(), ALL_IN, null);
        table.act(b.id(), CALL, null);
        table.vote(a.id(), 1, true);
        table.vote(b.id(), 1, true);
        assertThat(table.lastHandFor(a.id()).sevenTwo().total()).isEqualTo(40);
        assertThat(a.totalChips()).isEqualTo(2040);
        assertThat(b.totalChips()).isEqualTo(460);
        assertThat(table.handNet(a) + table.handNet(b)).isZero();
    }

    @Test void allDealtOpponentsPayEvenIfTheyFold() {
        table = new PokerTable(UUID.randomUUID(), "朋友", 3, 1000, 10, 20,
                () -> new Deck(java.util.List.of(new Card(Rank.TWO, Suit.HEARTS),
                        new Card(Rank.ACE, Suit.CLUBS), new Card(Rank.JACK, Suit.CLUBS),
                        new Card(Rank.SEVEN, Suit.SPADES), new Card(Rank.ACE, Suit.DIAMONDS),
                        new Card(Rank.JACK, Suit.DIAMONDS))));
        table.configureSevenTwo(3);
        a = table.join("A");
        b = table.join("B");
        var c = table.join("C");
        table.start(a.id());
        table.act(a.id(), ALL_IN, null);
        table.act(b.id(), FOLD, null);
        table.act(c.id(), FOLD, null);
        var transfer = table.lastHandFor(c.id()).sevenTwo();
        assertThat(transfer.payments()).containsOnly(entry(b.id(), 60), entry(c.id(), 60));
        assertThat(transfer.total()).isEqualTo(120);
        assertThat(table.players().stream().mapToInt(PlayerState::totalChips).sum()).isEqualTo(3000);
        assertThat(table.players().stream().mapToInt(table::handNet).sum()).isZero();
    }

    @Test void privateTablesAndInvalidAmountsAreRejected() {
        var ai = new PokerTable(UUID.randomUUID(), "AI", 6, 2000, 10, 20, true);
        assertThat(ai.sevenTwoBB()).isZero();
        assertThatThrownBy(() -> ai.configureSevenTwo(2)).isInstanceOf(IllegalArgumentException.class);
        var friends = new PokerTable(UUID.randomUUID(), "朋友", 6, 2000, 10, 20);
        assertThatThrownBy(() -> friends.configureSevenTwo(11)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> friends.configureSevenTwo(-1)).isInstanceOf(IllegalArgumentException.class);
    }
}
