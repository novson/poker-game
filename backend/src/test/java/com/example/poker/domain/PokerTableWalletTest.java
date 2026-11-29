package com.example.poker.domain;

import org.junit.jupiter.api.Test;
import com.example.poker.dto.TableViews;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 金币三层模型：账号金币（钱包）⊃ 本场比赛筹码（桌上 + 比赛备用）。
 * 入座只锁定「比赛带入」，其余留在钱包；追加带入从钱包再拿钱并抬高试算基准。
 */
class PokerTableWalletTest {
    // 默认比赛带入 10,000、最低带入 1,000、默认上桌 2,000、最高带入 4,000
    private final PokerTable table = new PokerTable(UUID.randomUUID(), "钱包桌", 6,
            10_000, 1_000, 2_000, 4_000, 10, 20, false);
    private final UUID aliceAccount = UUID.randomUUID();

    @Test
    void sitsDownWithASessionBuyInAndLeavesTheRestOfTheWalletOffTheTable() {
        PlayerState alice = table.join(aliceAccount, "Alice", 10_000, 50_000);
        assertThat(alice.chips()).isEqualTo(2_000);
        assertThat(alice.reserveChips()).isEqualTo(8_000);
        assertThat(alice.totalChips()).isEqualTo(10_000);
        assertThat(alice.totalBuyIn()).isEqualTo(10_000);
        assertThat(alice.walletChips()).isEqualTo(40_000);
        assertThat(alice.goldChips()).isEqualTo(50_000);

        // 没填比赛带入：取 min(默认比赛带入, 账号金币)
        PlayerState bob = table.join(UUID.randomUUID(), "Bob", null, 3_000);
        assertThat(bob.totalChips()).isEqualTo(3_000);
        assertThat(bob.walletChips()).isZero();

        assertThatThrownBy(() -> table.join(UUID.randomUUID(), "Carol", 500, 50_000))
                .hasMessageContaining("比赛带入不能低于最低带入");
        assertThatThrownBy(() -> table.join(UUID.randomUUID(), "Carol", 10_000, 2_000))
                .hasMessageContaining("账号可用筹码不足");

        // 钱包只有本人看得到
        TableViews.TableView view = TableViews.TableView.from(table, alice.id());
        TableViews.PlayerView mine = player(view, alice.id());
        TableViews.PlayerView theirs = player(view, bob.id());
        assertThat(mine.walletChips()).isEqualTo(40_000);
        assertThat(mine.goldChips()).isEqualTo(50_000);
        assertThat(mine.buyIn()).isEqualTo(10_000);
        assertThat(theirs.walletChips()).isNull();
        assertThat(theirs.goldChips()).isNull();
        assertThat(theirs.buyIn()).isEqualTo(3_000);
    }

    @Test
    void hidesTheWalletDuringALiveHand() {
        PlayerState alice = table.join(aliceAccount, "Alice", 10_000, 50_000);
        PlayerState bob = table.join(UUID.randomUUID(), "Bob", null, 10_000);

        table.start(alice.id());
        // 牌局进行中：钱包 / 账号总金币不下发
        TableViews.PlayerView mine = player(TableViews.TableView.from(table, alice.id()), alice.id());
        assertThat(mine.walletChips()).isNull();
        assertThat(mine.goldChips()).isNull();
        // 桌上筹码这些照常下发（盲注已下注，totalChips 里也含这一笔）
        assertThat(mine.chips()).isLessThan(2_000);
        assertThat(mine.totalChips()).isLessThanOrEqualTo(10_000);

        // 别的玩家看到的更不能有
        TableViews.PlayerView theirs = player(TableViews.TableView.from(table, bob.id()), bob.id());
        assertThat(theirs.walletChips()).isNull();
        assertThat(theirs.goldChips()).isNull();
    }

    @Test
    void rebuysFromTheWalletBetweenHandsAndRaisesTheSettlementBaseline() {
        PlayerState alice = table.join(aliceAccount, "Alice", 10_000, 50_000);
        PlayerState bob = table.join(UUID.randomUUID(), "Bob", null, 10_000);

        table.rebuy(alice.id(), 5_000);
        assertThat(alice.walletChips()).isEqualTo(35_000);
        assertThat(alice.reserveChips()).isEqualTo(13_000);
        assertThat(alice.totalBuyIn()).isEqualTo(15_000);
        assertThat(alice.goldChips()).isEqualTo(50_000);

        // 追加带入不算输赢：盈亏 = 比赛筹码 - 累计带入 = 0
        SettlementCalculator.Row row = table.settlementPlan().rows().stream()
                .filter(item -> item.playerId().equals(alice.id())).findFirst().orElseThrow();
        assertThat(row.bankroll()).isEqualTo(15_000);
        assertThat(row.current()).isEqualTo(15_000);
        assertThat(row.net()).isZero();

        assertThatThrownBy(() -> table.rebuy(alice.id(), 40_000)).hasMessageContaining("钱包金币不足");
        assertThatThrownBy(() -> table.rebuy(alice.id(), 0)).hasMessageContaining("必须大于 0");

        table.start(alice.id());
        assertThatThrownBy(() -> table.rebuy(alice.id(), 1_000)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void adminResetOnlyChangesTheWalletAndNeverTouchesTheSessionStack() {
        PlayerState alice = table.join(aliceAccount, "Alice", 10_000, 50_000);

        assertThat(table.resetAccountBankroll(aliceAccount, 12_000)).isTrue();
        assertThat(alice.chips()).isEqualTo(2_000);
        assertThat(alice.reserveChips()).isEqualTo(8_000);
        assertThat(alice.walletChips()).isEqualTo(2_000);
        assertThat(alice.goldChips()).isEqualTo(12_000);

        // 总金币不够比赛筹码：桌上不能被抹掉，钱包记 0
        table.resetAccountBankroll(aliceAccount, 5_000);
        assertThat(alice.walletChips()).isZero();
        assertThat(alice.goldChips()).isEqualTo(10_000);
        assertThat(table.resetAccountBankroll(UUID.randomUUID(), 1_000)).isFalse();
    }

    @Test
    void guestsKeepTheirRemainingAllowanceAsAVirtualWalletAndAiIsUnchanged() {
        PlayerState guest = table.join("Guest");
        assertThat(guest.chips()).isEqualTo(2_000);
        assertThat(guest.reserveChips()).isEqualTo(8_000);
        assertThat(guest.walletChips()).isZero();

        PlayerState smallGuest = table.join("Guest2", 3_000);
        assertThat(smallGuest.totalChips()).isEqualTo(3_000);
        assertThat(smallGuest.walletChips()).isEqualTo(7_000);

        PokerTable privateRoom = new PokerTable(UUID.randomUUID(), "AI 桌", 6,
                10_000, 1_000, 2_000, 4_000, 10, 20, true);
        PlayerState ai = privateRoom.joinAi("机器人");
        assertThat(ai.chips()).isEqualTo(2_000);
        assertThat(ai.reserveChips()).isEqualTo(8_000);
        assertThat(ai.walletChips()).isZero();
    }

    private static TableViews.PlayerView player(TableViews.TableView view, UUID playerId) {
        return view.players().stream().filter(item -> item.id().equals(playerId)).findFirst().orElseThrow();
    }
}
