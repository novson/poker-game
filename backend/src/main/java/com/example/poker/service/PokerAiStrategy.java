package com.example.poker.service;

import com.example.poker.domain.ActionType;
import com.example.poker.domain.TableForm;
import com.example.poker.domain.AiProfile;
import com.example.poker.domain.Card;
import com.example.poker.domain.HandEvaluator;
import com.example.poker.domain.Rank;
import com.example.poker.domain.Suit;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class PokerAiStrategy {
    private static final int DEFAULT_SIMULATIONS = 260;
    private final Random random;
    private final int simulations;

    public PokerAiStrategy() {
        this(new SecureRandom(), DEFAULT_SIMULATIONS);
    }

    PokerAiStrategy(Random random, int simulations) {
        this.random = random;
        this.simulations = simulations;
    }

    public Decision decide(Context context) {
        return decide(context, AiProfile.DEFAULT);
    }

    Decision decide(Context context, AiProfile profile) {
        return decide(context, profile, null, false);
    }

    // Adjust frequencies, never the equity calculation. Ignore tiny samples.
    record Read(double call, double attack) {}
    static Read read(String bot, TableForm.Stats opponent) {
        if (opponent == null || opponent.sample() < 4) return new Read(0, 0);
        double pressure = (opponent.raises() + 0.5 * opponent.shoves()) / opponent.sample() - .3;
        double folds = (double) opponent.folds() / opponent.sample() - .5;
        return switch (bot) {
            case "AI·小河", "AI·星尘" -> new Read(.022 * pressure, .25 * folds);
            case "AI·阿福" -> new Read(.045 * pressure, -.05 * pressure);
            case "AI·梅花", "AI·闪电" -> new Read(.012 * pressure, .16 * folds + .06 * pressure);
            case "AI·红桃" -> new Read(-.02 * pressure, -.07 * pressure);
            default -> new Read(.035 * pressure, .12 * folds);
        };
    }

    Decision decide(Context context, AiProfile profile, TableForm.Stats opponent, boolean tournament) {
        Read memory = read(context.identity(), opponent);
        int samples = switch (profile.level()) {
            case EASY -> 80;
            case STANDARD -> simulations;
            case ADVANCED -> 650;
        };
        double equity = estimateEquity(context.holeCards(), context.communityCards(), context.opponents(), samples);
        boolean tight = profile.style() == AiProfile.Style.TIGHT;
        boolean aggressive = profile.style() == AiProfile.Style.AGGRESSIVE;
        double potOdds = context.callAmount() == 0 ? 0
                : (double) context.callAmount() / Math.max(1, context.pot() + context.callAmount());
        // Keep individual tells in the public betting style, not in emotes before a decision.
        double aggression = switch (context.identity()) {
            case "AI·梅花" -> 1.12;
            case "AI·阿福" -> 0.94;
            case "AI·红桃" -> 0.90;
            case "AI·黑桃" -> 1.0;
            default -> 0.90 + Math.floorMod(context.identity().hashCode(), 25) / 100.0;
        };
        double looseness = (Math.floorMod(context.identity().hashCode() / 31, 9) - 4) / 100.0;
        if ("AI·红桃".equals(context.identity())) looseness = -0.04;
        if ("AI·黑桃".equals(context.identity())) looseness = 0;
        if (tight) {
            aggression *= 0.86;
            looseness -= 0.07;
        } else if (aggressive) {
            aggression *= 1.16;
            looseness += 0.04;
        }
        aggression *= 1 + memory.attack();
        looseness += memory.call();
        double positionBonus = context.latePosition() ? 0.035 : 0;
        double noise = (random.nextDouble() - 0.5) * switch (profile.level()) {
            case EASY -> 0.28;
            case STANDARD -> 0.06;
            case ADVANCED -> 0.02;
        };
        double adjustedEquity = equity + positionBonus + looseness + noise;
        double pressure = context.callAmount() / (double) Math.max(1, context.stack());
        double fairShare = 1.0 / (context.opponents() + 1.0);
        double equityEdge = equity - fairShare;

        if (context.callAmount() >= context.stack()) {
            boolean profitable = exactRiver(context.communityCards(), context.opponents())
                    ? equity >= potOdds : adjustedEquity >= potOdds + 0.035 || equity >= 0.72;
            return new Decision(profitable ? ActionType.ALL_IN : ActionType.FOLD, null, equity);
        }

        // Short stacks can open-shove without making a tiny raise that leaves them committed.
        if (tournament && context.communityCards().isEmpty() && context.canRaise()
                && context.stack() <= 10 * context.bigBlind() && context.currentBet() <= context.bigBlind()
                && adjustedEquity > fairShare + (context.latePosition() ? .04 : .10))
            return new Decision(ActionType.ALL_IN, null, equity);

        boolean premium = equity >= 0.78 || equityEdge >= 0.42;
        boolean strong = equity >= 0.62 || equityEdge >= 0.22;
        boolean profitableCall = adjustedEquity >= potOdds - 0.015;
        boolean cheapCall = context.callAmount() <= context.bigBlind() && equity >= (tight ? 0.32 : 0.22);

        if (context.callAmount() > 0 && !profitableCall && !cheapCall) {
            return new Decision(ActionType.FOLD, null, equity);
        }

        if (premium && context.canRaise()
                && context.stack() <= Math.max(context.pot(), context.bigBlind() * 4) * 2L) {
            return new Decision(ActionType.ALL_IN, null, equity);
        }

        double raiseThreshold = context.callAmount() == 0 ? fairShare + 0.18
                : Math.max(fairShare + 0.12, potOdds + 0.18);
        boolean valueRaise = context.canRaise() && adjustedEquity * aggression >= raiseThreshold
                && (strong || random.nextDouble() < (aggressive ? 0.65 : tight ? 0.20 : 0.38));
        boolean fox = "AI·小河".equals(context.identity());
        double bluffRate = aggressive ? 0.22 : tight ? 0.03 : fox ? 0.18 : 0.10;
        boolean selectiveBluff = context.canRaise() && context.callAmount() <= context.bigBlind()
                && context.opponents() == 1 && context.latePosition() && pressure < 0.10
                && equity >= 0.25 && equity < 0.48 && random.nextDouble() < bluffRate * aggression;

        if (valueRaise || selectiveBluff) {
            Integer raiseTo = raiseTarget(context, premium);
            if (raiseTo != null) return new Decision(ActionType.RAISE, raiseTo, equity,
                    fox && selectiveBluff && !valueRaise);
        }

        if (context.callAmount() > 0) return new Decision(ActionType.CALL, null, equity);
        return new Decision(ActionType.CHECK, null, equity);
    }

    static boolean exactRiver(List<Card> board, int opponents) {
        return opponents == 1 && board.size() == 5;
    }

    double estimateEquity(List<Card> holeCards, List<Card> communityCards, int opponents) {
        return estimateEquity(holeCards, communityCards, opponents, simulations);
    }

    private double estimateEquity(List<Card> holeCards, List<Card> communityCards, int opponents, int samples) {
        if (holeCards.size() != 2) throw new IllegalArgumentException("AI 必须有两张手牌");
        if (opponents <= 0) return 1.0;
        int rivalCount = opponents;
        List<Card> available = fullDeck();
        Set<Card> known = new HashSet<>(holeCards);
        known.addAll(communityCards);
        available.removeIf(known::contains);
        int cardsNeeded = rivalCount * 2 + (5 - communityCards.size());
        if (cardsNeeded > available.size()) throw new IllegalArgumentException("可模拟牌数不足");

        // On a heads-up river all 45 choose 2 holdings are equally likely under the random range.
        if (exactRiver(communityCards, rivalCount)) {
            var hero = HandEvaluator.bestOf(withBoard(holeCards, communityCards));
            double shares = 0;
            int combinations = 0;
            for (int i = 0; i < available.size(); i++) {
                for (int j = i + 1; j < available.size(); j++) {
                    var rival = List.of(available.get(i), available.get(j));
                    int comparison = hero.compareTo(HandEvaluator.bestOf(withBoard(rival, communityCards)));
                    shares += comparison > 0 ? 1 : comparison == 0 ? 0.5 : 0;
                    combinations++;
                }
            }
            return shares / combinations;
        }

        double result = 0;
        for (int simulation = 0; simulation < samples; simulation++) {
            Collections.shuffle(available, random);
            int cursor = 0;
            List<List<Card>> rivalCards = new ArrayList<>();
            for (int opponent = 0; opponent < rivalCount; opponent++) {
                rivalCards.add(List.of(available.get(cursor++), available.get(cursor++)));
            }
            List<Card> board = new ArrayList<>(communityCards);
            while (board.size() < 5) board.add(available.get(cursor++));

            var hero = HandEvaluator.bestOf(withBoard(holeCards, board));
            int tied = 1;
            boolean beaten = false;
            for (List<Card> rival : rivalCards) {
                int comparison = HandEvaluator.bestOf(withBoard(rival, board)).compareTo(hero);
                if (comparison > 0) {
                    beaten = true;
                    break;
                }
                if (comparison == 0) tied++;
            }
            if (!beaten) result += 1.0 / tied;
        }
        return result / samples;
    }

    private Integer raiseTarget(Context context, boolean premium) {
        // 加注上限就是「筹码全押」那一档。之前写死成 −1（为了绕开后端「达到全部筹码请用全押」），
        // 结果 AI 在筹码吃紧时会加注到只剩 1 枚，看着像出 bug。
        // 现在后端允许加注到填满（按全押语义处理），这里同步放开。
        int allInTarget = context.streetBet() + context.stack();
        int minimumTarget = context.currentBet() + context.minRaise();
        // 连全押都够不到最小加注 → 这一轮根本没法加注
        if (allInTarget < minimumTarget) return null;
        int potRaise = premium ? context.pot() * 3 / 4 : context.pot() / 2;
        int raiseSize = Math.max(context.minRaise(), Math.max(context.bigBlind(), potRaise));
        int rounded = roundUp(raiseSize, context.bigBlind());
        int target = context.currentBet() + rounded;
        // 想加的数额超过筹码 → 直接吸附到全押那一档，不要再留 1 枚
        if (target >= allInTarget) return allInTarget;
        return Math.max(target, minimumTarget);
    }

    private int roundUp(int amount, int unit) {
        int step = Math.max(1, unit);
        return ((amount + step - 1) / step) * step;
    }

    private List<Card> withBoard(List<Card> holeCards, List<Card> board) {
        List<Card> cards = new ArrayList<>(board);
        cards.addAll(holeCards);
        return cards;
    }

    private List<Card> fullDeck() {
        List<Card> cards = new ArrayList<>(52);
        for (Suit suit : Suit.values())
            for (Rank rank : Rank.values()) cards.add(new Card(rank, suit));
        return cards;
    }

    public record Context(String identity, List<Card> holeCards, List<Card> communityCards,
                          int opponents, int pot, int callAmount, int currentBet, int minRaise,
                          int bigBlind, int stack, int streetBet, boolean canRaise,
                          boolean latePosition) {}

    public record Decision(ActionType action, Integer raiseTo, double equity, boolean showIfUncalled) {
        public Decision(ActionType action, Integer raiseTo, double equity) {
            this(action, raiseTo, equity, false);
        }
    }
}
