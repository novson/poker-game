package com.example.poker.domain;

import java.util.List;

/**
 * 牌型的中文描述，带上点数。
 *
 * 光有「三条」说不清赢在什么牌上——玩家看到「三条 Q」才知道自己输在哪，
 * 也才看得出自己该打什么牌。所以摊牌文案里把关键点数写出来。
 *
 * 点数来源是 {@link HandValue#kickers()}，各牌型的语义：
 * 高牌/同花取最大点数，一对取对子点数，两对取大对小对，三条取三条点数，
 * 葫芦取三条与对子，四条取四条点数，顺子/同花顺取顺子最高牌。
 * 同花与同花顺还要花色，从最佳五张里取。
 */
public final class HandDescription {
    private HandDescription() {}

    public static String describe(HandValue value, List<Card> bestFive) {
        List<Integer> kickers = value.kickers();
        return switch (value.category()) {
            case HIGH_CARD -> "高牌 " + rank(kickers.get(0));
            case ONE_PAIR -> "一对 " + rank(kickers.get(0));
            case TWO_PAIR -> "两对 " + rank(kickers.get(0)) + " 和 " + rank(kickers.get(1));
            case THREE_OF_A_KIND -> "三条 " + rank(kickers.get(0));
            case STRAIGHT -> rank(kickers.get(0)) + " 高顺子";
            case FLUSH -> suit(bestFive) + "同花";
            case FULL_HOUSE -> "葫芦 " + rank(kickers.get(0)) + " 带 " + rank(kickers.get(1));
            case FOUR_OF_A_KIND -> "四条 " + rank(kickers.get(0));
            case STRAIGHT_FLUSH -> rank(kickers.get(0)) + " 高" + suit(bestFive) + "同花顺";
        };
    }

    /** 点数转成牌面写法：11→J、12→Q、13→K、14→A，其余就是数字。 */
    static String rank(int value) {
        return switch (value) {
            case 14 -> "A";
            case 13 -> "K";
            case 12 -> "Q";
            case 11 -> "J";
            default -> String.valueOf(value);
        };
    }

    /** 花色转中文；没有牌信息时返回空串（调用方拼起来不会出现多余空格）。 */
    static String suit(List<Card> cards) {
        if (cards == null || cards.isEmpty()) return "";
        return switch (cards.get(0).suit()) {
            case SPADES -> "黑桃";
            case HEARTS -> "红桃";
            case DIAMONDS -> "方块";
            case CLUBS -> "梅花";
        };
    }
}
