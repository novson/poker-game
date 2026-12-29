package com.example.poker.domain;

import com.example.poker.dto.TableViews;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.UUID;

import static com.example.poker.domain.ActionType.*;
import static org.assertj.core.api.Assertions.*;

class BombPotTest {
    private PokerTable table;

    private void seat(int interval, int blinds, String cards, int... stacks) {
        table = new PokerTable(UUID.randomUUID(), "朋友", 9, 5000, 10, 20,
                () -> cards.isEmpty() ? new Deck() : new Deck(Arrays.stream(cards.split(" "))
                        .map(c -> new Card(Rank.values()["23456789TJQKA".indexOf(c.charAt(0))],
                                Suit.values()["cdhs".indexOf(c.charAt(1))])).toList()));
        if (interval > 0) table.configureBombPot(new PokerTable.BombPot(interval, blinds));
        for (int i = 0; i < stacks.length; i++) table.join("P" + i, stacks[i]);
        start();
    }

    private UUID id(int i) { return table.players().get(i).id(); }
    private void start() { table.start(id(0)); }
    private void act(ActionType action) { table.act(table.currentPlayer().id(), action, null); }

    @Test void disabledIsNormalAndOnlyScheduledHandsSkipBlinds() {
        seat(0, 0, "", 1000, 1000);
        assertThat(table.bombPot()).isNull();
        assertThat(table.isBombHand()).isFalse();
        assertThat(table.pot()).isEqualTo(30);

        seat(2, 3, "", 1000, 1000);
        assertThat(table.phase()).isEqualTo(GamePhase.PRE_FLOP);
        act(FOLD);
        start();
        assertThat(table.dealerSeat()).isEqualTo(1);
        assertThat(table.currentPlayer().id()).isEqualTo(id(0));
        assertThat(table.pot()).isEqualTo(120);
        assertThat(table.phase()).isEqualTo(GamePhase.FLOP);
        act(FOLD);
        assertThat(table.lastHandFor(id(0)).events()).anyMatch(e -> e.text().contains("炸弹底池"))
                .noneMatch(e -> e.text().contains("小盲") || e.text().contains("大盲"));
        start();
        assertThat(table.isBombHand()).isFalse();
        assertThat(table.pot()).isEqualTo(30);
        assertThat(table.phase()).isEqualTo(GamePhase.PRE_FLOP);
        assertThat(table.dealerSeat()).isZero();
    }

    @Test void startsOnTheFlopWithNoCallAndOnlyChargesParticipants() {
        seat(1, 5, "7s Ac Jc 2h Ad Jd 9s 7c 7h 2s 8c Td", 1000, 1000, 1000);
        var view = TableViews.TableView.from(table, id(0));
        assertThat(view.bombHand()).isTrue();
        assertThat(view.bombPot().blinds()).isEqualTo(5);
        assertThat(view.communityCards()).containsExactly("7♣","7♥","2♠");
        assertThat(view.players().get(1).cards()).containsOnly("??");
        assertThat(table.currentBet()).isZero();
        assertThat(table.minimumRaiseTo()).isEqualTo(20);
        assertThat(table.currentPlayer().id()).isEqualTo(id(1));
        assertThat(table.players()).allSatisfy(p -> {
            assertThat(p.handBet()).isEqualTo(100);
            assertThat(p.streetBet()).isZero();
            assertThat(p.chips()).isEqualTo(900);
        });
        var late = table.join("后来", 1000);
        act(CHECK);
        table.act(id(2), RAISE, 20);
        act(CALL);
        act(FOLD);
        assertThat(table.phase()).isEqualTo(GamePhase.TURN);
        assertThat(table.pot()).isEqualTo(340);
        assertThat(late.chips()).isEqualTo(1000);
        assertThat(late.holeCards()).isEmpty();
    }

    @Test void shortStackCanWinMainPotButNotTheDeeperPlayersSidePot() {
        seat(1, 5, "As Kh Qh Ad Kd Qd 9s 2c 3h 7s 8c Td 8d Jc", 35, 600, 600);
        assertThat(table.pots()).containsExactly(105, 130);
        assertThat(table.players().get(0).status()).isEqualTo(PlayerStatus.ALL_IN);
        assertThat(table.currentPlayer().id()).isEqualTo(id(1));
        for (int i = 0; i < 6; i++) act(CHECK);
        assertThat(table.phase()).isEqualTo(GamePhase.SHOWDOWN);
        assertThat(table.players()).extracting(PlayerState::chips).containsExactly(105, 630, 500);
        assertThat(table.players().stream().mapToInt(table::handNet).sum()).isZero();
    }

    @Test void automaticRunoutRefundsUnmatchedContribution() {
        seat(1, 5, "As Kh Ad Kd 9s 2c 3h 7s 8c Td 8d Jc", 30, 1000);
        assertThat(table.phase()).isEqualTo(GamePhase.SHOWDOWN);
        assertThat(table.lastHandFor(id(0)).runoutFrom()).isEqualTo(3);
        assertThat(table.players()).extracting(PlayerState::chips).containsExactly(60, 970);
        assertThat(table.lastHandFor(id(0)).awards()).anyMatch(a -> a.refund() && a.amount() == 70);
    }

    @Test void nineShortStacksVoteOnceAndShareTheFlopAcrossBothBoards() {
        seat(2, 10, "", 200,200,200,200,200,200,200,200,200);
        for (int i = 0; i < 8; i++) act(FOLD);
        table.configureRunTwice(true);
        start();
        assertThat(table.voteView(id(0)).required()).isEqualTo(9);
        assertThat(table.phase()).isEqualTo(GamePhase.FLOP);
        for (int i = 0; i < 9; i++) table.vote(id(i), 2, true);
        var result = table.lastHandFor(id(0));
        assertThat(result.boards()).hasSize(2);
        assertThat(result.boards().get(0).subList(0,3)).isEqualTo(result.boards().get(1).subList(0,3));
        assertThat(table.players().stream().mapToInt(PlayerState::chips).sum()).isEqualTo(1800);
    }

    @Test void combinesWithSevenTwoSquidAndChipPlansWithoutDoubleCounting() {
        table = new PokerTable(UUID.randomUUID(), "朋友", 2, 5000, 1, 1000, 5000, 10, 20, true, 1, 1,
                () -> new Deck(Arrays.stream("7s Ac 2h Ad 9s 7c 7h 2s".split(" "))
                        .map(c -> new Card(Rank.values()["23456789TJQKA".indexOf(c.charAt(0))],
                                Suit.values()["cdhs".indexOf(c.charAt(1))])).toList()), java.time.Clock.systemUTC());
        table.configureBombPot(new PokerTable.BombPot(1, 5));
        table.configureSevenTwo(2);
        var winner = table.join("A", 1000);
        var payer = table.join("B", 1000);
        start();
        table.planChips(id(1), 1, PlayerState.PlanAction.TOP_UP, 1000);
        act(FOLD);
        table.settleChipPlans();
        assertThat(winner.chips()).isEqualTo(1160);
        assertThat(payer.chips()).isEqualTo(1000);
        assertThat(table.lastHandFor(id(1)).sevenTwo().total()).isEqualTo(40);
        assertThat(table.squidPenaltyPaid(id(1))).isEqualTo(20);
        assertThat(table.handNet(payer)).isEqualTo(-160);
        assertThat(winner.goldChips() + payer.goldChips()).isEqualTo(10000);
        assertThat(winner.form().honors().bombs()).isOne();
        assertThat(winner.form().honors().sevenTwos()).isOne();
        assertThat(winner.form().honors().bestGain()).isEqualTo(100);
        assertThat(payer.form().honors().squids()).isOne();
    }

    @Test void validatesStakesAndPreventsMidTableChanges() {
        table = new PokerTable(UUID.randomUUID(), "AI", 3, 3000, 10, 20, true);
        assertThatThrownBy(() -> table.configureBombPot(new PokerTable.BombPot(0, 5))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> table.configureBombPot(new PokerTable.BombPot(10, 11))).isInstanceOf(IllegalArgumentException.class);
        table.configureBombPot(new PokerTable.BombPot(1, 5));
        table.join("我");
        table.joinAi("AI");
        start();
        assertThat(table.phase()).isEqualTo(GamePhase.FLOP);
        assertThatThrownBy(() -> table.configureBombPot(null)).isInstanceOf(IllegalStateException.class);
        var race = new PokerTable(UUID.randomUUID(), "赛", 3, 3000, 15, 30, true);
        race.configureTournament(Tournament.Format.TURBO);
        assertThatThrownBy(() -> race.configureBombPot(new PokerTable.BombPot(5, 5))).isInstanceOf(IllegalArgumentException.class);
    }
}
