package com.example.poker.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 牌型描述必须带上点数：玩家看到「三条 Q」才知道输赢在哪，
 * 光有「三条」说不清楚是哪三条。
 */
class HandDescriptionTest {
    private static final Card SPADE_A = new Card(Rank.ACE, Suit.SPADES);
    private static final Card HEART_A = new Card(Rank.ACE, Suit.HEARTS);
    private static final Card SPADE_K = new Card(Rank.KING, Suit.SPADES);
    private static final Card SPADE_Q = new Card(Rank.QUEEN, Suit.SPADES);
    private static final Card CLUB_Q = new Card(Rank.QUEEN, Suit.CLUBS);
    private static final Card HEART_Q = new Card(Rank.QUEEN, Suit.HEARTS);
    private static final Card SPADE_FIVE = new Card(Rank.FIVE, Suit.SPADES);
    private static final Card SPADE_TWO = new Card(Rank.TWO, Suit.SPADES);
    private static final Card CLUB_NINE = new Card(Rank.NINE, Suit.CLUBS);
    private static final Card DIAMOND_NINE = new Card(Rank.NINE, Suit.DIAMONDS);

    @Test
    void describesEveryCategoryWithItsKeyRanks() {
        assertThat(HandDescription.describe(
                new HandValue(HandCategory.HIGH_CARD, List.of(14, 13, 12, 9, 2)), List.of(SPADE_A)))
                .isEqualTo("高牌 A");
        assertThat(HandDescription.describe(
                new HandValue(HandCategory.ONE_PAIR, List.of(14, 13, 9, 4)), List.of(HEART_A)))
                .isEqualTo("一对 A");
        assertThat(HandDescription.describe(
                new HandValue(HandCategory.TWO_PAIR, List.of(14, 9, 7)), List.of(HEART_A)))
                .isEqualTo("两对 A 和 9");
        assertThat(HandDescription.describe(
                new HandValue(HandCategory.THREE_OF_A_KIND, List.of(12, 9, 4)), List.of(SPADE_Q)))
                .isEqualTo("三条 Q");
        assertThat(HandDescription.describe(
                new HandValue(HandCategory.FULL_HOUSE, List.of(13, 5)), List.of(SPADE_K)))
                .isEqualTo("葫芦 K 带 5");
        assertThat(HandDescription.describe(
                new HandValue(HandCategory.FOUR_OF_A_KIND, List.of(9, 5)), List.of(CLUB_NINE)))
                .isEqualTo("四条 9");
        assertThat(HandDescription.describe(
                new HandValue(HandCategory.STRAIGHT, List.of(14)), List.of(SPADE_A)))
                .isEqualTo("A 高顺子");
        assertThat(HandDescription.describe(
                new HandValue(HandCategory.STRAIGHT, List.of(10)), List.of(SPADE_TWO)))
                .isEqualTo("10 高顺子");
    }

    @Test
    void namesTheSuitForFlushes() {
        assertThat(HandDescription.describe(
                new HandValue(HandCategory.FLUSH, List.of(14, 13, 9, 5, 2)), List.of(SPADE_A)))
                .isEqualTo("黑桃同花");
        assertThat(HandDescription.describe(
                new HandValue(HandCategory.STRAIGHT_FLUSH, List.of(14)), List.of(HEART_A)))
                .isEqualTo("A 高红桃同花顺");
    }

    @Test
    void ranksUseFaceLetters() {
        assertThat(HandDescription.rank(14)).isEqualTo("A");
        assertThat(HandDescription.rank(13)).isEqualTo("K");
        assertThat(HandDescription.rank(12)).isEqualTo("Q");
        assertThat(HandDescription.rank(11)).isEqualTo("J");
        assertThat(HandDescription.rank(10)).isEqualTo("10");
        assertThat(HandDescription.rank(2)).isEqualTo("2");
    }

    @Test
    void describesRealEvaluatedHands() {
        // 三条 Q：Q♠ Q♣ Q♥ + 其它两张
        List<Card> threeQueens = List.of(SPADE_Q, CLUB_Q, HEART_Q, SPADE_FIVE, SPADE_TWO);
        HandValue value = HandEvaluator.bestOf(threeQueens);
        assertThat(value.category()).isEqualTo(HandCategory.THREE_OF_A_KIND);
        assertThat(HandDescription.describe(value, HandEvaluator.bestFive(threeQueens)))
                .isEqualTo("三条 Q");

        // 一对 9
        List<Card> pairOfNines = List.of(CLUB_NINE, DIAMOND_NINE, SPADE_A, SPADE_K, SPADE_TWO);
        HandValue pair = HandEvaluator.bestOf(pairOfNines);
        assertThat(HandDescription.describe(pair, HandEvaluator.bestFive(pairOfNines)))
                .isEqualTo("一对 9");
    }
}
