package com.example.poker.domain;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PokerTableLifecycleTest {
    private final MutableClock clock = new MutableClock();
    private final PokerTable table = new PokerTable(UUID.randomUUID(), "生命周期", 3,
            1_000, 10, 20, Deck::new, clock);

    @Test
    void letsAPlayerChangeToAnEmptySeatAndRejectsTakenOrOutOfRangeSeats() {
        PokerTable room = new PokerTable(UUID.randomUUID(), "换座", 6, 1_000, 10, 20, Deck::new, clock);
        PlayerState alice = room.join("Alice");
        PlayerState bob = room.join("Bob");
        assertThat(alice.seat()).isEqualTo(0);
        assertThat(bob.seat()).isEqualTo(1);

        room.changeSeat(bob.id(), bob.reconnectToken(), 4);
        assertThat(bob.seat()).isEqualTo(4);
        assertThat(room.players()).extracting(PlayerState::seat).containsExactly(0, 4);

        assertThatThrownBy(() -> room.changeSeat(alice.id(), alice.reconnectToken(), 4))
                .hasMessageContaining("座位已被占用");
        assertThatThrownBy(() -> room.changeSeat(alice.id(), alice.reconnectToken(), 6))
                .hasMessageContaining("座位号无效");
        assertThatThrownBy(() -> room.changeSeat(alice.id(), alice.reconnectToken(), -1))
                .hasMessageContaining("座位号无效");
    }

    @Test
    void refusesToChangeSeatDuringAHand() {
        PokerTable room = new PokerTable(UUID.randomUUID(), "换座", 6, 1_000, 10, 20, Deck::new, clock);
        PlayerState alice = room.join("Alice");
        PlayerState bob = room.join("Bob");
        room.start(alice.id());
        assertThatThrownBy(() -> room.changeSeat(bob.id(), bob.reconnectToken(), 3))
                .hasMessageContaining("两局之间");
    }

    @Test
    void handsTheOwnerRoleToTheNextSeatedHumanWhenTheOwnerLeaves() {
        PlayerState alice = table.join("Alice");
        PlayerState bob = table.join("Bob");
        PlayerState carol = table.join("Carol");
        assertThat(table.isOwner(alice.id())).isTrue();

        // 非创建人离桌：创建人不变
        table.requestLeave(bob.id(), bob.reconnectToken());
        table.removeLeavingPlayers();
        assertThat(table.ownerPlayerId()).isEqualTo(alice.id());

        // 创建人离桌：顺时针下一位真人（按座位）接手
        table.requestLeave(alice.id(), alice.reconnectToken());
        table.removeLeavingPlayers();
        assertThat(table.ownerPlayerId()).isEqualTo(carol.id());
        assertThat(table.canSettle(carol.id())).isTrue();
        table.setSettlementOpen(carol.id(), true);
    }

    @Test
    void skipsAiWhenHandingOverTheOwnerRoleAndClearsItWhenNobodyIsLeft() {
        // 私人桌才能加 AI
        PokerTable room = new PokerTable(UUID.randomUUID(), "AI 桌", 3, 1_000, 10, 1_000, 1_000, 10, 20, true);
        PlayerState alice = room.join("Alice");
        PlayerState ai = room.joinAi("机器人");
        PlayerState bob = room.join("Bob");
        assertThat(room.isOwner(alice.id())).isTrue();
        assertThat(ai.seat()).isEqualTo(1);

        // AI 正好坐在创建人的下一位：必须跳过，交给再下一位的真人 Bob
        room.requestLeave(alice.id(), alice.reconnectToken());
        room.removeLeavingPlayers();
        assertThat(room.ownerPlayerId()).isEqualTo(bob.id());
        assertThat(room.isOwner(ai.id())).isFalse();

        // 最后一个真人也走了：只剩 AI，创建人清空
        room.requestLeave(bob.id(), bob.reconnectToken());
        room.removeLeavingPlayers();
        assertThat(room.ownerPlayerId()).isNull();
    }

    @Test
    void keepsAQueuedAllInPlayerEligibleUntilSettlementAndReusesTheirSeat() {
        PlayerState alice = table.join("Alice");
        PlayerState bob = table.join("Bob");
        table.start(alice.id());
        table.act(alice.id(), ActionType.ALL_IN, null);
        table.requestLeave(alice.id(), alice.reconnectToken());

        assertThat(alice.leaving()).isTrue();
        assertThat(table.removeLeavingPlayers()).isEmpty();
        assertThat(alice.status()).isEqualTo(PlayerStatus.ALL_IN);
        table.act(bob.id(), ActionType.CALL, null);
        assertThat(table.phase()).isEqualTo(GamePhase.SHOWDOWN);
        assertThat(alice.totalChips() + bob.totalChips()).isEqualTo(2_000);
        int settled = alice.totalChips();
        assertThat(table.removeLeavingPlayers()).containsExactly(alice);
        assertThat(alice.chips()).isZero();
        assertThat(alice.reserveChips()).isEqualTo(settled);
        assertThat(table.join("Carol").seat()).isEqualTo(alice.seat());
    }

    @Test
    void seatsAPlayerDuringAHandAndDealsThemInFromTheNextHand() {
        PlayerState alice = table.join("Alice");
        table.join("Bob");
        table.start(alice.id());
        int potBeforeJoin = table.pot();
        assertThat(table.phase()).isEqualTo(GamePhase.PRE_FLOP);

        PlayerState carol = table.join("Carol");
        assertThat(carol.status()).isEqualTo(PlayerStatus.SITTING);
        assertThat(carol.holeCards()).isEmpty();
        assertThat(table.pot()).isEqualTo(potBeforeJoin);
        assertThat(table.currentPlayer().id()).isNotEqualTo(carol.id());
        assertThat(table.message()).contains("下一局");

        // 本手照常在原有两人之间进行
        while (table.phase() != GamePhase.SHOWDOWN) {
            PlayerState current = table.currentPlayer();
            table.act(current.id(), ActionType.FOLD, null);
        }
        assertThat(carol.status()).isEqualTo(PlayerStatus.SITTING);
        assertThat(carol.holeCards()).isEmpty();

        // 下一局开始参与
        table.start(alice.id());
        assertThat(carol.status()).isEqualTo(PlayerStatus.ACTIVE);
        assertThat(carol.holeCards()).hasSize(2);
        assertThat(table.players()).hasSize(3);
    }

    @Test
    void stillRefusesASeatWhenTheTableIsFullMidHand() {
        PlayerState alice = table.join("Alice");
        table.join("Bob");
        table.join("Carol");
        table.start(alice.id());
        assertThatThrownBy(() -> table.join("Dave")).hasMessageContaining("牌桌已满");
    }

    @Test
    void rejectsAnUnauthenticatedLeaveAndCanLeaveBeforeTheFirstHand() {
        PlayerState alice = table.join("Alice");
        assertThatThrownBy(() -> table.requestLeave(alice.id(), UUID.randomUUID()))
                .hasMessageContaining("重连凭证无效");
        assertThat(alice.leaving()).isFalse();
        table.requestLeave(alice.id(), alice.reconnectToken());
        assertThat(table.removeLeavingPlayers()).containsExactly(alice);
        assertThat(alice.totalChips()).isEqualTo(1_000);
        assertThat(table.players()).isEmpty();
    }

    @Test
    void foldsOnlyAfterTheDeadlineAndDoesNotExpireTheFollowingTurn() {
        PlayerState alice = table.join("Alice");
        table.join("Bob");
        table.join("Carol");
        table.start(alice.id());
        PlayerState current = table.currentPlayer();
        clock.advance(24);
        assertThat(table.expireTurn(clock.instant())).isFalse();
        clock.advance(1);
        assertThat(table.expireTurn(clock.instant())).isTrue();
        assertThat(current.status()).isEqualTo(PlayerStatus.FOLDED);
        assertThat(current.timedOut()).isTrue();
        assertThat(table.currentPlayer().id()).isNotEqualTo(current.id());
        assertThat(table.expireTurn(clock.instant())).isFalse();
        assertThat(table.pot()).isEqualTo(30);
    }

    @Test
    void checksForFreeAndNeverFoldsAnAllInPlayer() {
        PlayerState alice = table.join("Alice");
        PlayerState bob = table.join("Bob");
        table.start(alice.id());
        table.act(alice.id(), ActionType.CALL, null);
        clock.advance(25);
        assertThat(table.expireTurn(clock.instant())).isTrue();
        assertThat(table.phase()).isEqualTo(GamePhase.FLOP);
        assertThat(bob.status()).isEqualTo(PlayerStatus.ACTIVE);
        assertThat(bob.timedOut()).isTrue();
        table.act(bob.id(), ActionType.ALL_IN, null);
        clock.advance(25);
        assertThat(table.expireTurn(clock.instant())).isTrue();
        assertThat(table.phase()).isEqualTo(GamePhase.SHOWDOWN);
        assertThat(bob.status()).isEqualTo(PlayerStatus.ALL_IN);
        assertThat(alice.totalChips() + bob.totalChips()).isEqualTo(2_000);
        assertThat(table.expireTurn(clock.instant())).isFalse();
        table.start(alice.id());
        assertThat(alice.timedOut()).isFalse();
        assertThat(bob.timedOut()).isFalse();
    }

    @Test
    void aManualActionAndTimeoutCanOnlyAdvanceTheOriginalTurnOnce() throws Exception {
        PlayerState alice = table.join("Alice");
        table.join("Bob");
        table.join("Carol");
        table.start(alice.id());
        clock.advance(25);
        var ready = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var manual = executor.submit(() -> {
                ready.await();
                try { table.act(alice.id(), ActionType.CALL, null); return true; }
                catch (IllegalStateException ignored) { return false; }
            });
            var timeout = executor.submit(() -> { ready.await(); return table.expireTurn(clock.instant()); });
            ready.countDown();
            boolean acted = manual.get(2, TimeUnit.SECONDS);
            boolean expired = timeout.get(2, TimeUnit.SECONDS);
            assertThat(acted ^ expired).isTrue();
            assertThat(table.currentPlayer().id()).isNotEqualTo(alice.id());
            assertThat(table.pot()).isEqualTo(acted ? 50 : 30);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void recoveryKeepsLongerTurnsAndProvidesGraceForExpiredTurns() {
        var host = table.join("Alice");
        table.join("Bob");
        table.start(host.id());
        long deadline = table.actionDeadlineEpochMillis();
        clock.advance(2);
        table.resumeAfterRestart();
        assertThat(table.actionDeadlineEpochMillis()).isEqualTo(deadline);
        clock.advance(60);
        table.resumeAfterRestart();
        clock.advance(9);
        assertThat(table.expireTurn(clock.instant())).isFalse();
        clock.advance(1);
        assertThat(table.expireTurn(clock.instant())).isTrue();
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-09-12T00:00:00Z");
        void advance(long seconds) { now = now.plusSeconds(seconds); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
