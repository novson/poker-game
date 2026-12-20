package com.example.poker.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 「加注可以填满全部筹码」的边界。
 *
 * 以前加注上限被写死成「全部筹码 − 1」，玩家在输入框里最多只能填到剩 1 枚，
 * 于是出现「提示要花 9、实际只放 9 却还剩 1 枚」的糊涂账。
 * 现在填满 = 全押，前后端语义一致。
 *
 * 两人桌：seat 0 是庄家兼小盲（5），seat 1 是大盲（10），seat 0 先行动。
 */
class PokerTableAllInRaiseTest {

    @Test
    void acceptsARaiseThatFillsTheWholeStackAndTreatsItAsAllIn() {
        PokerTable table = table(1_000);
        PlayerState alice = table.join("Alice");
        table.join("Bob");
        table.start(alice.id());

        // Alice 是小盲，已投 5，手里 995；加注到 1000 = 一次把筹码填满
        assertThat(alice.streetBet()).isEqualTo(5);
        assertThat(alice.chips()).isEqualTo(995);

        table.act(alice.id(), ActionType.RAISE, 1_000);

        assertThat(alice.chips()).isZero();
        assertThat(alice.status()).isEqualTo(PlayerStatus.ALL_IN);
        assertThat(alice.streetBet()).isEqualTo(1_000);
        assertThat(table.currentBet()).isEqualTo(1_000);
        assertThat(table.message()).contains("全押");
    }

    @Test
    void rejectsARaiseBeyondTheStack() {
        PokerTable table = table(1_000);
        PlayerState alice = table.join("Alice");
        table.join("Bob");
        table.start(alice.id());

        // Alice 只有 995 筹码，最多加注到 1000；填 1001 必须被拒，而不是悄悄按全押处理
        assertThatThrownBy(() -> table.act(alice.id(), ActionType.RAISE, 1_001))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("超过你的筹码");
    }

    @Test
    void acceptsAShortAllInFillEvenWhenItIsBelowTheMinimumRaise() {
        PokerTable table = table(1_000);
        PlayerState alice = table.join("Alice");
        PlayerState bob = table.join("Bob");
        table.start(alice.id());

        // Alice 先加注到 60（Bob 已投大盲 10，需要补到 60）
        table.act(alice.id(), ActionType.RAISE, 60);
        assertThat(table.currentBet()).isEqualTo(60);
        assertThat(table.minRaise()).isEqualTo(50);
        // Bob 跟注到 60，进入 FLOP（FLOP 里轮到 Bob 先行动）
        table.act(bob.id(), ActionType.CALL, null);
        assertThat(table.phase()).isEqualTo(GamePhase.FLOP);

        // 把 Alice 的筹码削到 5：填到 5 是短全押（幅度不足最小加注 50），应当合法
        alice.transferChips(alice.chips() - 5);
        assertThat(alice.chips()).isEqualTo(5);

        // FLOP 顺序：Bob → Alice
        table.act(bob.id(), ActionType.CHECK, null);
        // Alice 在 FLOP 行动：填到 5（streetBet 0 + chips 5）= 一次短全押
        table.act(alice.id(), ActionType.RAISE, 5);

        assertThat(alice.chips()).isZero();
        assertThat(alice.status()).isEqualTo(PlayerStatus.ALL_IN);
        assertThat(table.currentBet()).isEqualTo(5);
    }

    @Test
    void keepsTheRaiseBelowTheStackAsANormalRaise() {
        PokerTable table = table(1_000);
        PlayerState alice = table.join("Alice");
        table.join("Bob");
        table.start(alice.id());

        // 填到 900：还有 95 筹码在手里，不该转成全押
        table.act(alice.id(), ActionType.RAISE, 900);

        assertThat(alice.chips()).isEqualTo(100);
        assertThat(alice.status()).isEqualTo(PlayerStatus.ACTIVE);
        assertThat(table.currentBet()).isEqualTo(900);
        assertThat(table.message()).contains("加注至 900");
    }

    private PokerTable table(int startingChips) {
        return new PokerTable(UUID.randomUUID(), "填满加注测试", 2, startingChips, 5, 10);
    }
}
