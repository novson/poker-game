package com.example.poker.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PokerTableChipsTest {
    @Test
    void transfersChipsBetweenTableAndReserveBetweenHands() {
        PokerTable table = moneyTable();
        // 比赛带入 10,000：默认上桌 2,000，其余 8,000 是比赛备用
        PlayerState alice = table.join("Alice", 10_000);
        assertThat(alice.chips()).isEqualTo(2_000);
        assertThat(alice.reserveChips()).isEqualTo(8_000);
        assertThat(alice.walletChips()).isZero();

        table.cashOut(alice.id(), 500);
        assertThat(alice.chips()).isEqualTo(1_500);
        assertThat(alice.reserveChips()).isEqualTo(8_500);

        table.topUp(alice.id(), 500);
        assertThat(alice.chips()).isEqualTo(2_000);
        assertThat(alice.reserveChips()).isEqualTo(8_000);

        table.cashOut(alice.id(), 1_000);
        assertThat(alice.chips()).isEqualTo(1_000);
        assertThat(alice.reserveChips()).isEqualTo(9_000);

        table.cashOut(alice.id(), 1_000);
        assertThat(alice.chips()).isZero();
        assertThat(alice.reserveChips()).isEqualTo(10_000);
    }

    @Test
    void topsUpOnlyFromTheSessionReserveAndNeedsARebuyWhenItIsEmpty() {
        PokerTable table = moneyTable();
        // 游客额度 10,000，比赛带入只带 3,000：2,000 上桌、1,000 备用、7,000 留在虚拟钱包
        PlayerState alice = table.join("Alice", 3_000);
        table.join("Bob", 3_000);
        assertThat(alice.reserveChips()).isEqualTo(1_000);
        assertThat(alice.walletChips()).isEqualTo(7_000);

        table.topUp(alice.id(), 1_000);
        assertThatThrownBy(() -> table.topUp(alice.id(), 1)).hasMessageContaining("备用筹码不足");
        // 补码不能越过比赛筹码去动钱包，要先追加带入
        table.rebuy(alice.id(), 1_000);
        assertThat(alice.walletChips()).isEqualTo(6_000);
        assertThat(alice.totalBuyIn()).isEqualTo(4_000);
        table.topUp(alice.id(), 1_000);
        assertThat(alice.chips()).isEqualTo(4_000);
        assertThat(alice.goldChips()).isEqualTo(10_000);
    }

    @Test
    void enforcesBuyInAndBetweenHandLimits() {
        PokerTable table = moneyTable();
        PlayerState alice = table.join("Alice", 2_000);
        PlayerState bob = table.join("Bob", 2_000);

        // 比赛带入只看下限（最低带入）和钱包，上桌金额由服务端按默认带入放
        assertThatThrownBy(() -> table.join("Carol", 500)).hasMessageContaining("最低带入 1000");
        assertThatThrownBy(() -> table.join("Carol", 11_000)).hasMessageContaining("账号可用筹码不足");
        assertThatThrownBy(() -> table.topUp(alice.id(), 2_001)).hasMessageContaining("最高带入");
        assertThatThrownBy(() -> table.cashOut(alice.id(), 1_500)).hasMessageContaining("至少 1000");

        table.start(alice.id());
        assertThatThrownBy(() -> table.topUp(bob.id(), 500)).hasMessageContaining("两局之间");
        assertThatThrownBy(() -> table.cashOut(bob.id(), 500)).hasMessageContaining("两局之间");
        assertThatThrownBy(() -> table.rebuy(bob.id(), 1_000)).hasMessageContaining("两局之间");
    }

    private PokerTable moneyTable() {
        return new PokerTable(UUID.randomUUID(), "资金测试", 6,
                10_000, 1_000, 2_000, 4_000, 10, 20, false);
    }
}
