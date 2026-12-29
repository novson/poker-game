package com.example.poker.service;

import com.example.poker.domain.ActionType;
import com.example.poker.domain.AiProfile;
import com.example.poker.domain.Card;
import com.example.poker.domain.Rank;
import com.example.poker.domain.Suit;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class PokerAiStrategyTest {

    @Test
    void returnsCertainEquityWhenNoOpponentRemains() {
        PokerAiStrategy strategy = new PokerAiStrategy(new java.util.Random(7), 100);
        double equity = strategy.estimateEquity(
                List.of(card(Rank.ACE, Suit.SPADES), card(Rank.KING, Suit.SPADES)), List.of(), 0);
        assertThat(equity).isEqualTo(1.0);
    }

    @Test
    void splitsEquityExactlyWhenTheBoardForcesATie() {
        PokerAiStrategy strategy = new PokerAiStrategy(new java.util.Random(11), 120);
        List<Card> board = List.of(card(Rank.TEN, Suit.HEARTS), card(Rank.JACK, Suit.HEARTS),
                card(Rank.QUEEN, Suit.HEARTS), card(Rank.KING, Suit.HEARTS),
                card(Rank.ACE, Suit.HEARTS));
        double equity = strategy.estimateEquity(
                List.of(card(Rank.TWO, Suit.CLUBS), card(Rank.THREE, Suit.DIAMONDS)), board, 1);
        assertThat(equity).isEqualTo(0.5);
    }
    @Test
    void recognizesPremiumAndWeakStartingHands() {
        double aces = strategy(7).estimateEquity(
                List.of(card(Rank.ACE, Suit.SPADES), card(Rank.ACE, Suit.HEARTS)), List.of(), 1);
        double sevenTwo = strategy(7).estimateEquity(
                List.of(card(Rank.SEVEN, Suit.CLUBS), card(Rank.TWO, Suit.DIAMONDS)), List.of(), 1);

        assertThat(aces).isGreaterThan(0.75);
        assertThat(sevenTwo).isLessThan(0.40);
        assertThat(aces - sevenTwo).isGreaterThan(0.40);
    }

    @Test
    void foldsWeakHandToAnExpensiveMultiwayCall() {
        PokerAiStrategy.Decision decision = strategy(11).decide(context(
                List.of(card(Rank.SEVEN, Suit.CLUBS), card(Rank.TWO, Suit.DIAMONDS)),
                List.of(), 3, 200, 500, 2_000, false));

        assertThat(decision.action()).isEqualTo(ActionType.FOLD);
    }

    @Test
    void raisesForValueWithANutFlush() {
        PokerAiStrategy.Decision decision = strategy(13).decide(context(
                List.of(card(Rank.ACE, Suit.HEARTS), card(Rank.NINE, Suit.HEARTS)),
                List.of(card(Rank.KING, Suit.HEARTS), card(Rank.QUEEN, Suit.HEARTS),
                        card(Rank.TWO, Suit.HEARTS)),
                1, 400, 40, 1_960, true));

        assertThat(decision.action()).isEqualTo(ActionType.RAISE);
        assertThat(decision.raiseTo()).isGreaterThan(40);
        assertThat(decision.equity()).isGreaterThan(0.90);
    }

    @Test
    void onlyCallsAllInWhenEquitySupportsThePotOdds() {
        PokerAiStrategy strong = strategy(17);
        PokerAiStrategy.Decision aces = strong.decide(context(
                List.of(card(Rank.ACE, Suit.SPADES), card(Rank.ACE, Suit.HEARTS)),
                List.of(), 1, 1_000, 1_000, 1_000, false));
        PokerAiStrategy.Decision weak = strategy(17).decide(context(
                List.of(card(Rank.SEVEN, Suit.CLUBS), card(Rank.TWO, Suit.DIAMONDS)),
                List.of(), 1, 200, 1_000, 1_000, false));

        assertThat(aces.action()).isEqualTo(ActionType.ALL_IN);
        assertThat(weak.action()).isEqualTo(ActionType.FOLD);
    }

    @Test
    void enumeratesAllRiverHandsIncludingSplitPotsEvenWithOneSimulation() {
        var board = List.of(card(Rank.TWO, Suit.SPADES), card(Rank.TWO, Suit.HEARTS),
                card(Rank.TWO, Suit.CLUBS), card(Rank.TWO, Suit.DIAMONDS), card(Rank.THREE, Suit.HEARTS));
        var hole = List.of(card(Rank.KING, Suit.CLUBS), card(Rank.FOUR, Suit.DIAMONDS));
        // 38 cards below K, three remaining kings, four aces.
        assertThat(new PokerAiStrategy(new Random(1), 1).estimateEquity(hole, board, 1))
                .isEqualTo((703 + 117 * 0.5) / 990);
    }

    @Test
    void neverFoldsAnUnbeatableBoardToAnAllIn() {
        var board = List.of(card(Rank.TEN, Suit.HEARTS), card(Rank.JACK, Suit.HEARTS),
                card(Rank.QUEEN, Suit.HEARTS), card(Rank.KING, Suit.HEARTS), card(Rank.ACE, Suit.HEARTS));
        var hole = List.of(card(Rank.TWO, Suit.CLUBS), card(Rank.THREE, Suit.DIAMONDS));
        assertThat(strategy(12).decide(context(hole, board, 1, 1000, 1000, 1000, false)).action())
                .isEqualTo(ActionType.ALL_IN);
    }

    @Test
    void stylesChangeMarginalCallsWithoutChangingRiverEquity() {
        var board = List.of(card(Rank.TWO, Suit.SPADES), card(Rank.TWO, Suit.HEARTS),
                card(Rank.TWO, Suit.CLUBS), card(Rank.TWO, Suit.DIAMONDS), card(Rank.THREE, Suit.HEARTS));
        var hole = List.of(card(Rank.TEN, Suit.CLUBS), card(Rank.FOUR, Suit.DIAMONDS));
        var spot = new PokerAiStrategy.Context("A", hole, board, 1, 630, 370, 370, 20, 20, 1000, 0, false, true);
        var tight = strategy(8).decide(spot, new AiProfile(AiProfile.Level.ADVANCED, AiProfile.Style.TIGHT));
        var loose = strategy(8).decide(spot, new AiProfile(AiProfile.Level.ADVANCED, AiProfile.Style.AGGRESSIVE));
        assertThat(tight.equity()).isEqualTo(loose.equity());
        assertThat(tight.action()).isEqualTo(ActionType.FOLD);
        assertThat(loose.action()).isEqualTo(ActionType.CALL);
    }

    private PokerAiStrategy strategy(long seed) {
        return new PokerAiStrategy(new Random(seed), 1_200);
    }

    private PokerAiStrategy.Context context(List<Card> holeCards, List<Card> board, int opponents,
                                            int pot, int call, int stack, boolean canRaise) {
        return new PokerAiStrategy.Context("AI·测试", holeCards, board, opponents, pot, call,
                call, 20, 20, stack, 0, canRaise, true);
    }

    private Card card(Rank rank, Suit suit) {
        return new Card(rank, suit);
    }

    @Test
    void personalitiesReactDifferentlyOnlyAfterFourCompletedHands() {
        var few = new com.example.poker.domain.TableForm.Stats(3,0,0,0,1000,"",3,3,0,1,0);
        assertThat(PokerAiStrategy.read("AI·阿福", few)).isEqualTo(new PokerAiStrategy.Read(0,0));
        var pressure = new com.example.poker.domain.TableForm.Stats(8,3,0,500,1000,"",8,7,1,2,0);
        assertThat(PokerAiStrategy.read("AI·阿福", pressure).call()).isPositive();
        assertThat(PokerAiStrategy.read("AI·红桃", pressure).call()).isNegative();
        assertThat(PokerAiStrategy.read("AI·小河", pressure).attack()).isNegative();
    }
}
