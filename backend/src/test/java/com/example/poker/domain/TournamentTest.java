package com.example.poker.domain;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

class TournamentTest {
    private PokerTable race(int seats, Tournament.Format format) {
        var table = new PokerTable(UUID.randomUUID(), "决赛桌", seats, format.stack, 1,
                format.stack, seats * format.stack, format.small(1), format.big(1), true, false, 0, 0);
        table.configureTournament(format);
        table.join("Alice");
        for (int i = 1; i < seats; i++) table.joinAi("bot" + i);
        return table;
    }

    @Test
    void freezesStacksAndChangesBlindsOnlyBetweenHands() {
        var table = race(9, Tournament.Format.MAIN);
        var me = table.players().get(0).id();
        assertThatThrownBy(() -> table.topUp(me, 1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> table.cashOut(me, 1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> table.rebuy(me, 100)).isInstanceOf(IllegalStateException.class);
        assertThat(table.canSettle(me)).isFalse();
        for (int hand = 1; hand <= 9; hand++) {
            table.start(me);
            assertThat(table.pot()).isEqualTo(hand <= 8 ? 500 : 800);
            assertThat(table.currentBet()).isEqualTo(hand <= 8 ? 200 : 300);
            assertThat(table.tournamentView().level()).isEqualTo(hand <= 8 ? 1 : 2);
            assertThat(table.players()).allSatisfy(p -> assertThat(p.holeCards()).hasSize(2));
            while (table.currentPlayer() != null) table.act(table.currentPlayer().id(), ActionType.FOLD, null);
            assertThat(table.players().stream().mapToInt(PlayerState::chips).sum()).isEqualTo(540000);
        }
        assertThat(table.tournamentView().highlights()).hasSize(3);
        assertThat(table.players().get(0).form().stats().played()).isEqualTo(9);
    }

    @Test
    void shortBigBlindPaysLiveBlindFirstAndAnteOnlyGoesIntoMainPot() {
        for (int stack : new int[]{1, 80, 250, 400}) {
            var table = race(3, Tournament.Format.MAIN);
            var big = table.players().get(2);
            big.pay(60000 - stack);
            table.start(table.players().get(0).id());
            assertThat(big.streetBet()).isEqualTo(Math.min(200, stack));
            assertThat(big.ante()).isEqualTo(Math.max(0, stack - 200));
            assertThat(table.currentBet()).isEqualTo(200);
            table.act(table.currentPlayer().id(), ActionType.ALL_IN, null);
            table.act(table.currentPlayer().id(), ActionType.CALL, null);
            var review = table.lastHandFor(big.id());
            assertThat(review.awards().stream().filter(a -> a.pool() == 0).mapToInt(PokerTable.PotAward::amount).sum())
                    .isEqualTo(3 * Math.min(stack, 200) + big.ante());
            assertThat(review.awards().stream().mapToInt(PokerTable.PotAward::amount).sum()).isEqualTo(120000 + stack);
            assertThat(table.players().stream().mapToInt(PlayerState::chips).sum()).isEqualTo(120000 + stack);
        }
    }

    @Test
    void playsThroughKnockoutsToOneChampionWithoutRevivingBustedSeats() {
        for (int seats = 2; seats <= 9; seats++) {
            var table = race(seats, Tournament.Format.TURBO);
            var me = table.players().get(0).id();
            for (int hand = 0; hand < 80 && table.tournamentView().alive() > 1; hand++) {
                table.start(me);
                while (table.currentPlayer() != null) {
                    var actor = table.currentPlayer();
                    table.act(actor.id(), actor.raiseAllowed() ? ActionType.ALL_IN : ActionType.CALL, null);
                }
                assertThat(table.players().stream().mapToInt(PlayerState::chips).sum()).isEqualTo(seats * 3000);
                assertThat(table.tournamentView().alive()).isEqualTo((int)table.players().stream().filter(p -> p.chips()>0).count());
            }
            var result = table.tournamentView();
            assertThat(result.places()).hasSize(seats).containsEntry(result.champion(), 1);
            assertThatThrownBy(() -> table.start(me)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void simultaneousKnockoutsUseStartingChipsAndAllowTies() {
        var t = new Tournament(Tournament.Format.MAIN);
        var ps = race(4,Tournament.Format.MAIN).players();
        for (int i=1; i<4; i++) ps.get(i).pay(60000);
        t.finish(ps, Map.of(ps.get(0).id(),1000,ps.get(1).id(),500,ps.get(2).id(),400,ps.get(3).id(),400),
                new PokerTable.HandReview(1, List.of(),2300,"",null,List.of(),List.of()));
        assertThat(t.view(1,4).places()).containsEntry(ps.get(1).id(),2)
                .containsEntry(ps.get(2).id(),3).containsEntry(ps.get(3).id(),3);
    }

    @Test
    void paidTournamentAwardsGrossPrizeOnceFromFinalRank() {
        var t = new Tournament(Tournament.Format.MAIN);
        var ps = race(4, Tournament.Format.MAIN).players();
        t.configureWallet(UUID.randomUUID(), ps.get(0).id(), 2000, 4);
        for (int i=1; i<4; i++) ps.get(i).pay(60000);
        t.finish(ps, Map.of(ps.get(0).id(),1000,ps.get(1).id(),500,ps.get(2).id(),400,ps.get(3).id(),400),
                new PokerTable.HandReview(1, List.of(),2300,"",null,List.of(),List.of()));
        assertThat(t.view(1,4).entryFee()).isEqualTo(2000);
        assertThat(t.view(1,4).reward()).isEqualTo(5200);
        assertThat(Tournament.prizes(1000,900).get(5)).isEqualTo(new Tournament.PrizeBand(46,135,1500));
    }

    @Test
    void titlesAndRecentActionsChangeAsOldHandsDropOutOfMemory() {
        var form = new TableForm();
        for (int i = 0; i < 3; i++) {
            form.raise();
            form.raise();
            form.finish(false, true, 500, 2000, 2200);
        }
        assertThat(form.stats().title()).isEqualTo("连胜之星");
        assertThat(form.stats().raises()).isEqualTo(3);
        form.finish(true, false, 0, 2200, 2000);
        assertThat(form.stats().title()).isEqualTo("全押先锋");
        for (int i = 0; i < 11; i++) form.finish(true, false, 0, 2000, 1900);
        assertThat(form.stats()).isEqualTo(new TableForm.Stats(15,3,0,500,2200,"耐心猎手",12,0,12,0,12));
    }

    @Test
    void noCallReturnsUnmatchedChipsWithoutInflatingHighlights() {
        var table = race(2, Tournament.Format.TURBO);
        var hero = table.players().get(0);
        table.start(hero.id());
        table.act(hero.id(), ActionType.ALL_IN, null);
        table.act(table.currentPlayer().id(), ActionType.FOLD, null);
        var review = table.lastHandFor(hero.id());
        assertThat(review.awards()).extracting(PokerTable.PotAward::amount).containsExactly(90,2970);
        assertThat(review.awards().get(1).refund()).isTrue();
        assertThat(hero.chips()).isEqualTo(3060);
        assertThat(review.pot()).isEqualTo(90);
        assertThat(table.tournamentView().highlights().get(0).pot()).isEqualTo(90);
    }

    @Test
    void mainEventBalancesTablesAndAwardsAll54MillionToOneChampion() {
        var table = race(9, Tournament.Format.MAIN_900);
        var me = table.players().get(0).id();
        var state = table.tournamentView();
        assertThat(state.alive()).isEqualTo(900);
        assertThat(state.field().tables()).isEqualTo(100);
        assertThat(state.field().average()).isEqualTo(60000);
        assertThat(state.field().rank()).isOne();
        boolean playedFinal = false;
        for (int n = 1; n <= 400 && state.champion() == null; n++) {
            boolean last = state.field().finalTable();
            var before = state;
            table.start(me);
            int local = (int) table.players().stream().filter(p -> !p.holeCards().isEmpty()).count();
            if (last) {
                playedFinal = true;
                assertThat(local).isEqualTo(before.alive());
            } else {
                assertThat(local).isEqualTo((before.alive() + before.field().tables()-1) / before.field().tables());
            }
            while (table.currentPlayer() != null) {
                var p = table.currentPlayer();
                table.act(p.id(), ActionType.FOLD, null);
                if (!p.ai()) assertThat(table.fastForward()).isEqualTo(!last);
            }
            state = table.tournamentView();
            assertThat(state.alive()).isBetween(1, before.alive());
            assertThat(state.field().tables()).isEqualTo((state.alive()+8)/9);
            if (last) assertThat(state.fastForward()).isFalse();
            if (before.places().containsKey(me)) assertThat(state.places()).containsEntry(me, before.places().get(me));
        }
        assertThat(playedFinal).isTrue();
        assertThat(state.champion()).isNotNull();
        assertThat(state.alive()).isOne();
        assertThat(state.field().leaders()).singleElement().satisfies(p -> assertThat(p.chips()).isEqualTo(54000000));
    }

    @Test
    void pausedHumanTurnCannotTimeOutOrActUntilResumed() {
        var table = race(2, Tournament.Format.MAIN);
        var hero = table.players().get(0);
        table.start(hero.id());
        assertThat(table.currentPlayer()).isSameAs(hero);
        long deadline = table.actionDeadlineEpochMillis();
        table.pause(hero.id(), true);
        assertThat(table.expireTurn(java.time.Instant.ofEpochMilli(deadline).plusSeconds(86400))).isFalse();
        assertThatThrownBy(() -> table.act(hero.id(), ActionType.FOLD, null)).hasMessageContaining("继续比赛");
        table.pause(hero.id(), false);
        assertThat(table.actionDeadlineEpochMillis()).isGreaterThanOrEqualTo(deadline);
        assertThat(table.currentPlayer()).isSameAs(hero);
        assertThat(table.expireTurn(java.time.Instant.ofEpochMilli(table.actionDeadlineEpochMillis()))).isTrue();
    }
}
