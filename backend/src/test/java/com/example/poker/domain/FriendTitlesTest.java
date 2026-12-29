package com.example.poker.domain;

import com.example.poker.dto.TableViews;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.UUID;

import static com.example.poker.domain.ActionType.*;
import static org.assertj.core.api.Assertions.assertThat;

class FriendTitlesTest {
    private PokerTable table;

    private void seat(String cards, int bombBlinds, int... stacks) {
        table = new PokerTable(UUID.randomUUID(), "朋友", 9, 5000, 10, 20,
                () -> new Deck(Arrays.stream(cards.split(" "))
                        .map(c -> new Card(Rank.values()["23456789TJQKA".indexOf(c.charAt(0))],
                                Suit.values()["cdhs".indexOf(c.charAt(1))])).toList()));
        if (bombBlinds > 0) table.configureBombPot(new PokerTable.BombPot(1, bombBlinds));
        for (int i = 0; i < stacks.length; i++) table.join("P" + i, stacks[i]);
        start();
    }

    private void start() { table.start(table.players().get(0).id()); }
    private void act(ActionType action) { table.act(table.currentPlayer().id(), action, null); }
    private TableForm.Honors honors(int seat) {
        return TableViews.TableView.from(table, table.players().get(0).id()).players().get(seat).honors();
    }

    @Test void behindOnTurnAndSoleWinnerOnRiverCountsOnceAndOnlyAfterSettlement() {
        seat("As Kh Ad Kd 9s 2c 3h 7s 8c Td 8d Kc", 0, 1000, 1000);
        act(ALL_IN);
        assertThat(honors(0).allIns()).isZero();
        act(CALL);
        assertThat(honors(0).allIns()).isOne();
        assertThat(honors(1).allIns()).isOne();
        assertThat(honors(0).rivers()).isZero();
        assertThat(honors(1).rivers()).isOne();
        assertThat(honors(1).bestGain()).isEqualTo(1000);
        table.settleChipPlans();
        assertThat(honors(1).rivers()).isOne();
    }

    @Test void forcedAllInDoesNotCountAsVoluntaryAndSidePotWinnerGetsNoMainPotTitle() {
        seat("Kh As Qh Kd Ad Qd 9s 2c 3h 7s 8c Td 8d Kc", 5, 35, 600, 600);
        for (int i = 0; i < 6; i++) act(CHECK);
        assertThat(honors(0).allIns()).isZero();
        assertThat(honors(0).bombs()).isOne();
        assertThat(honors(0).rivers()).isOne();
        assertThat(honors(0).bestGain()).isEqualTo(70);
        assertThat(honors(1).bestGain()).isEqualTo(30);
        assertThat(honors(1).bombs()).isZero();
        assertThat(honors(1).rivers()).isZero();
    }

    @Test void boardTieDoesNotAwardRiverOrBomb() {
        seat("As Kh Ad Kd 9s 2c 3c 4c 8d 5c 8h 6c", 5, 1000, 1000);
        act(ALL_IN);
        act(CALL);
        for (int i = 0; i < 2; i++) {
            assertThat(honors(i).bombs()).isZero();
            assertThat(honors(i).rivers()).isZero();
            assertThat(honors(i).bestGain()).isZero();
        }
    }

    @Test void foldsToPressureExcludeWalksUncalledChipsAndEarlierStreets() {
        seat("As Kh Ad Kd 9s 2c 3h 7s", 0, 1000, 1000);
        act(ALL_IN);
        act(FOLD);
        assertThat(honors(0).steals()).isOne();
        assertThat(honors(0).bestGain()).isEqualTo(20);
        assertThat(TableViews.TableView.from(table, table.players().get(1).id())
                .players().get(0).cards()).containsOnly("??");
        start();
        act(FOLD);
        assertThat(honors(0).steals()).isOne();
        start();
        table.act(table.currentPlayer().id(), RAISE, 60);
        act(CALL);
        act(FOLD);
        assertThat(honors(0).steals()).isOne();
        assertThat(honors(0).allIns()).isOne();
        assertThat(honors(0).bestGain()).isEqualTo(60);
    }

    @Test void aiTablesOnlyExposeExistingForm() {
        table = new PokerTable(UUID.randomUUID(), "AI", 3, 3000, 10, 20, true);
        table.join("我");
        table.joinAi("AI");
        start();
        act(FOLD);
        assertThat(honors(0)).isNull();
        assertThat(honors(1)).isNull();
        assertThat(table.players().get(0).form().stats().played()).isOne();
    }
}
