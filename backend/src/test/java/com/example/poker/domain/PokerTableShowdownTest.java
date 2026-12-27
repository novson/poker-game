package com.example.poker.domain;

import com.example.poker.dto.TableViews;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PokerTableShowdownTest {
    private final MutableClock clock = new MutableClock();
    private final PokerTable table = new PokerTable(UUID.randomUUID(), "摊牌桌", 3,
            1_000, 10, 20, Deck::new, clock);

    private static List<String> cardsSeenBy(PokerTable table, UUID winnerId, UUID viewerId) {
        return TableViews.TableView.from(table, viewerId).players().stream()
                .filter(player -> player.id().equals(winnerId))
                .findFirst().orElseThrow().cards();
    }

    /** 让当前该行动的人弃牌，直到牌局结束（其他人弃光 → 无人争抢获胜）。 */
    private PlayerState foldToAnUncontestedWin() {
        for (int guard = 0; guard < 8 && table.phase() != GamePhase.SHOWDOWN; guard++) {
            PlayerState current = table.currentPlayer();
            if (current == null) break;
            table.act(current.id(), ActionType.FOLD, null);
        }
        return table.players().stream().filter(player -> player.status() != PlayerStatus.FOLDED)
                .findFirst().orElseThrow();
    }

    @Test
    void readsLegacyHandReviewsAndRoundTripsNewAwards() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String old = """
                {"handNumber":1,"pot":30,"events":[],"result":"Alice 赢得 30"}
                """;
        var legacy = mapper.readValue(old, PokerTable.HandReview.class);
        assertThat(legacy.contenders()).isEmpty();
        assertThat(legacy.awards()).isEmpty();
        assertThat(legacy.runoutFrom()).isNull();
        var first = table.join("Alice");
        table.join("Bob");
        table.start(first.id());
        table.act(table.currentPlayer().id(), ActionType.ALL_IN, null);
        table.act(table.currentPlayer().id(), ActionType.CALL, null);
        var review = table.lastHandFor(first.id());
        assertThat(mapper.readValue(mapper.writeValueAsBytes(review), PokerTable.HandReview.class)).isEqualTo(review);
    }

    @Test
    void tracksTheLastStreetWithBettingWithoutRevealingPendingHands() {
        for (int size : List.of(3, 4, 5)) {
            PokerTable game = new PokerTable(UUID.randomUUID(), "测试桌", 2, 1000, 10, 20, Deck::new, clock);
            var first = game.join("Alice");
            game.join("Bob");
            game.start(first.id());
            game.act(game.currentPlayer().id(), ActionType.CALL, null);
            while (game.communityCards().size() < size) game.act(game.currentPlayer().id(), ActionType.CHECK, null);
            var shover = game.currentPlayer();
            game.act(shover.id(), ActionType.ALL_IN, null);
            var caller = game.currentPlayer();
            assertThat(cardsSeenBy(game, shover.id(), caller.id())).containsOnly("??");
            assertThat(game.lastHandFor(caller.id())).isNull();
            game.act(caller.id(), ActionType.CALL, null);
            var review = game.lastHandFor(caller.id());
            assertThat(review.runoutFrom()).isEqualTo(size == 5 ? null : Integer.valueOf(size));
            assertThat(review.awards().stream().mapToInt(PokerTable.PotAward::amount).sum()).isEqualTo(review.pot());
        }
    }

    @Test
    void hidesTheWinnersCardsWhenEveryoneElseFolds() {
        PlayerState alice = table.join("Alice");
        PlayerState bob = table.join("Bob");
        table.start(alice.id());
        PlayerState winner = foldToAnUncontestedWin();
        PlayerState loser = winner.id().equals(alice.id()) ? bob : alice;

        assertThat(table.phase()).isEqualTo(GamePhase.SHOWDOWN);
        assertThat(table.showdownWinner(winner.id())).isTrue();
        assertThat(table.revealed(winner.id())).isFalse();
        assertThat(table.comparedShowdown()).isFalse();
        assertThat(table.lastHandFor(winner.id()).runoutFrom()).isNull();
        assertThat(table.lastHandFor(winner.id()).contenders()).isEmpty();

        // 输了的人看不到赢家的底牌，赢家自己看得见
        assertThat(cardsSeenBy(table, winner.id(), loser.id())).containsOnly("??");
        assertThat(cardsSeenBy(table, winner.id(), winner.id())).doesNotContain("??");
        // 朋友桌两人可各自决定是否亮牌
        assertThat(table.canShowCards(winner.id())).isTrue();
        assertThat(table.canShowCards(loser.id())).isTrue();
    }

    @Test
    void keepsTheResultOnScreenForAFewSecondsAfterAnUncontestedWin() {
        table.join("Alice");
        table.join("Bob");
        table.start(table.players().get(0).id());
        foldToAnUncontestedWin();

        long holdUntil = table.showdownHoldUntilEpochMillis();
        assertThat(holdUntil).isGreaterThan(clock.instant().toEpochMilli());
        assertThat(holdUntil - clock.instant().toEpochMilli()).isEqualTo(5_000L);
    }

    @Test
    void keepsTheResultOnScreenAfterAComparedShowdownToo() {
        table.join("Alice");
        table.join("Bob");
        table.start(table.players().get(0).id());
        table.act(table.currentPlayer().id(), ActionType.ALL_IN, null);
        table.act(table.currentPlayer().id(), ActionType.CALL, null);

        // 真摊牌也一样：结果先留 5 秒，「开始下一局」不该立刻冒出来
        assertThat(table.comparedShowdown()).isTrue();
        assertThat(table.showdownHoldUntilEpochMillis() - clock.instant().toEpochMilli()).isEqualTo(5_000L);
    }

    @Test
    void letsTheWinnerRevealTheCardsToEveryone() {
        PlayerState alice = table.join("Alice");
        PlayerState bob = table.join("Bob");
        table.start(alice.id());
        PlayerState winner = foldToAnUncontestedWin();
        PlayerState loser = winner.id().equals(alice.id()) ? bob : alice;

        table.showCards(winner.id(), winner.reconnectToken());

        assertThat(table.revealed(winner.id())).isTrue();
        assertThat(cardsSeenBy(table, winner.id(), loser.id())).doesNotContain("??");
        assertThat(table.canShowCards(winner.id())).isFalse();
        assertThat(table.message()).contains("亮出了底牌");
    }

    @Test
    void foldedPlayerMayShowAfterOthersCompareButNeverDuringPlay() {
        PlayerState owner = table.join("Alice");
        table.join("Bob");
        table.join("Carol");
        table.start(owner.id());
        PlayerState folded = table.currentPlayer();
        table.act(folded.id(), ActionType.FOLD, null);
        assertThatThrownBy(() -> table.showCards(folded.id(), folded.reconnectToken()))
                .isInstanceOf(IllegalStateException.class);
        PlayerState viewer = table.currentPlayer();
        table.act(viewer.id(), ActionType.ALL_IN, null);
        table.act(table.currentPlayer().id(), ActionType.CALL, null);

        assertThat(table.comparedShowdown()).isTrue();
        assertThat(table.canShowCards(viewer.id())).isFalse();
        assertThat(table.canShowCards(folded.id())).isTrue();
        assertThat(cardsSeenBy(table, folded.id(), viewer.id())).containsOnly("??");
        table.showCards(folded.id(), folded.reconnectToken());
        assertThat(cardsSeenBy(table, folded.id(), viewer.id())).doesNotContain("??");
        assertThat(table.canShowCards(folded.id())).isFalse();
        assertThat(table.showdownWinner(folded.id())).isFalse();
    }

    @Test
    void privateTableStillRestrictsRevealsToTheWinner() {
        PokerTable ai = new PokerTable(UUID.randomUUID(), "AI", 2, 1000, 10, 20, true);
        PlayerState owner = ai.join("Alice");
        ai.join("Bob");
        ai.start(owner.id());
        PlayerState folded = ai.currentPlayer();
        ai.act(folded.id(), ActionType.FOLD, null);
        assertThat(ai.canShowCards(folded.id())).isFalse();
        assertThatThrownBy(() -> ai.showCards(folded.id(), folded.reconnectToken()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void stillShowsTheCardsWhenTheHandGoesToARealShowdown() {
        table.join("Alice");
        table.join("Bob");
        table.start(table.players().get(0).id());
        PlayerState first = table.currentPlayer();
        table.act(first.id(), ActionType.ALL_IN, null);
        table.act(table.currentPlayer().id(), ActionType.CALL, null);

        assertThat(table.phase()).isEqualTo(GamePhase.SHOWDOWN);
        assertThat(table.comparedShowdown()).isTrue();
        // 真摊牌照旧把还在局里的底牌亮出来
        for (PlayerState player : table.players()) {
            if (player.status() == PlayerStatus.FOLDED) continue;
            assertThat(cardsSeenBy(table, player.id(), table.players().get(0).id())).doesNotContain("??");
        }
    }

    @Test
    void offersNoRevealButtonWhenTheHandWasAlreadyCompared() {
        table.join("Alice");
        table.join("Bob");
        table.start(table.players().get(0).id());
        PlayerState first = table.currentPlayer();
        table.act(first.id(), ActionType.ALL_IN, null);
        table.act(table.currentPlayer().id(), ActionType.CALL, null);

        assertThat(table.comparedShowdown()).isTrue();
        // 真摊牌底牌本来就公开了，不能再冒出「亮出我的底牌」
        for (PlayerState player : table.players()) {
            assertThat(table.canShowCards(player.id())).isFalse();
        }
        PlayerState winner = table.players().stream().filter(player -> table.showdownWinner(player.id()))
                .findFirst().orElseThrow();
        assertThatThrownBy(() -> table.showCards(winner.id(), winner.reconnectToken()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("已经摊牌比过牌");
    }

    @Test
    void forgetsTheRevealOnTheNextHand() {
        PlayerState alice = table.join("Alice");
        PlayerState bob = table.join("Bob");
        table.start(alice.id());
        PlayerState winner = foldToAnUncontestedWin();
        table.showCards(winner.id(), winner.reconnectToken());
        assertThat(table.revealed(winner.id())).isTrue();

        table.start(alice.id());
        assertThat(table.revealed(winner.id())).isFalse();
        assertThat(table.canShowCards(winner.id())).isFalse();
        assertThat(table.showdownHoldUntilEpochMillis()).isZero();
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
