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

        assertThatThrownBy(() -> table.cashOut(alice.id(), 500)).hasMessageContaining("最高带入");
        table.topUp(alice.id(), 2_000);
        assertThatThrownBy(() -> table.cashOut(alice.id(), 4_000)).hasMessageContaining("最高带入");
        alice.win(800);
        assertThatThrownBy(() -> table.cashOut(alice.id(), 799)).hasMessageContaining("最高带入");
        table.cashOut(alice.id(), 800);
        assertThat(alice.chips()).isEqualTo(4_000);
        assertThat(alice.reserveChips()).isEqualTo(6_800);
    }

    @Test
    void plansArePrivateAndUseTheFinalStackOnce() {
        var table = new PokerTable(UUID.randomUUID(), "Friends", 2, 9000, 600, 1500, 2500, 10, 20, false);
        var alice = table.join("Alice", 1500);
        var bob = table.join("Bob", 5000);
        table.topUp(bob.id(), 1000);
        table.start(alice.id());
        assertThatThrownBy(() -> table.planChips(alice.id(), 1, PlayerState.PlanAction.TOP_UP, 2501))
                .isInstanceOf(IllegalArgumentException.class);
        table.planChips(alice.id(), 1, PlayerState.PlanAction.TOP_UP, 2300);
        table.planChips(bob.id(), 1, PlayerState.PlanAction.CASH_OUT, null);
        var view = com.example.poker.dto.TableViews.TableView.from(table, bob.id());
        assertThat(view.players().get(0).chipPlan()).isNull();
        assertThat(alice.chips()).isEqualTo(1490);
        table.act(alice.id(), ActionType.FOLD, null);
        table.settleChipPlans();
        table.settleChipPlans();
        assertThat(alice.chips()).isEqualTo(2300);
        assertThat(alice.totalBuyIn()).isEqualTo(2310);
        assertThat(table.handNet(alice)).isEqualTo(-10);
        assertThat(alice.status()).isEqualTo(PlayerStatus.FOLDED);
        assertThat(alice.chipPlan()).isNull();
        assertThat(bob.chips()).isEqualTo(2500);
        assertThat(bob.reserveChips()).isEqualTo(2510);
    }

    @Test
    void adjustPlanTopsUpBelowTargetAndCashesOutAboveIt() {
        var table = new PokerTable(UUID.randomUUID(), "Friends", 2, 9000, 600, 1500, 2500, 10, 20, false);
        var alice = table.join("Alice", 1500);
        var bob = table.join("Bob", 5000);
        table.topUp(bob.id(), 1000);
        table.start(alice.id());
        assertThatThrownBy(() -> table.planChips(alice.id(), 1, PlayerState.PlanAction.ADJUST, 2501))
                .isInstanceOf(IllegalArgumentException.class);
        table.planChips(alice.id(), 1, PlayerState.PlanAction.ADJUST, 2500);
        table.planChips(bob.id(), 1, PlayerState.PlanAction.ADJUST, 2500);
        table.act(alice.id(), ActionType.FOLD, null);
        table.settleChipPlans();
        // Alice 桌上 1,490 < 2,500：补到目标（备用不足部分从钱包追加）
        assertThat(alice.chips()).isEqualTo(2500);
        assertThat(alice.reserveChips()).isZero();
        assertThat(alice.totalBuyIn()).isEqualTo(2510);
        assertThat(table.handNet(alice)).isEqualTo(-10);
        // Bob 桌上 2,510 > 2,500：把多出的 10 回收到备用
        assertThat(bob.chips()).isEqualTo(2500);
        assertThat(bob.reserveChips()).isEqualTo(2510);
    }

    @Test
    void refillsOnlyAfterThePotIsAwardedAndNeverCreatesChips() {
        for (int bankroll : new int[]{1900, 3000, 9000}) {
            var cards = java.util.List.of(
                    new Card(Rank.TWO, Suit.CLUBS), new Card(Rank.ACE, Suit.HEARTS),
                    new Card(Rank.TWO, Suit.DIAMONDS), new Card(Rank.ACE, Suit.CLUBS),
                    new Card(Rank.KING, Suit.DIAMONDS), new Card(Rank.THREE, Suit.SPADES),
                    new Card(Rank.FIVE, Suit.HEARTS), new Card(Rank.EIGHT, Suit.CLUBS),
                    new Card(Rank.TEN, Suit.CLUBS), new Card(Rank.JACK, Suit.DIAMONDS),
                    new Card(Rank.KING, Suit.CLUBS), new Card(Rank.QUEEN, Suit.SPADES));
            var table = new PokerTable(UUID.randomUUID(), "Friends", 2, 9000, 600, 1500, 2500, 10, 20,
                    false, 0, 0, () -> new Deck(cards), java.time.Clock.systemUTC());
            var alice = table.join(UUID.randomUUID(), "Alice", bankroll == 9000 ? 3000 : 1700, bankroll);
            var bob = table.join("Bob", 1500);
            table.start(alice.id());
            table.planChips(alice.id(), 1, PlayerState.PlanAction.TOP_UP, 2200);
            table.planChips(alice.id(), 1, PlayerState.PlanAction.CANCEL, null);
            table.act(alice.id(), ActionType.ALL_IN, null);
            table.settleChipPlans();
            assertThat(alice.chips()).isZero();
            table.act(bob.id(), ActionType.CALL, null);
            table.settleChipPlans();
            assertThat(alice.chips()).isEqualTo(bankroll == 1900 ? 0 : 600);
            assertThat(alice.goldChips()).isEqualTo(bankroll - 1500);
            assertThat(alice.totalBuyIn()).isEqualTo(bankroll == 3000 ? 2100 : bankroll == 9000 ? 3000 : 1700);
            assertThat(table.handNet(alice)).isEqualTo(-1500);
        }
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
        assertThatThrownBy(() -> table.cashOut(alice.id(), 1_500)).hasMessageContaining("最高带入");

        table.start(alice.id());
        assertThatThrownBy(() -> table.topUp(bob.id(), 500)).hasMessageContaining("两局之间");
        assertThatThrownBy(() -> table.cashOut(bob.id(), 500)).hasMessageContaining("两局之间");
        assertThatThrownBy(() -> table.rebuy(bob.id(), 1_000)).hasMessageContaining("两局之间");
    }

    @Test
    void zeroStackStopsTheEntireFriendTableUntilFundedOrGone() {
        var table = new PokerTable(UUID.randomUUID(), "Friends", 3, 50000, 1000, 1000, 2000, 25, 50, false);
        var host = table.join("Host");
        var guest = table.join("Guest");
        var out = table.join("Out");
        out.transferChips(1000);
        assertThatThrownBy(() -> table.start(host.id())).hasMessageContaining("补码或离桌");
        assertThat(table.handNumber()).isZero();
        assertThat(guest.chips()).isEqualTo(1000);
        table.topUp(out.id(), 1000);
        table.start(host.id());
        assertThat(table.handNumber()).isOne();
    }

    @Test
    void lowerPresetNeverTakesAwayWinningsAndLateRequestsExpire() {
        var clock = java.time.Clock.fixed(java.time.Instant.EPOCH, java.time.ZoneOffset.UTC);
        var table = new PokerTable(UUID.randomUUID(), "Friends", 2, 50000, 1000, 1000, 2000, 25, 50,
                false, 0, 0, Deck::new, clock);
        var a = table.join("A");
        var b = table.join("B");
        table.start(a.id());
        table.planChips(b.id(), 1, PlayerState.PlanAction.TOP_UP, 1000);
        table.act(a.id(), ActionType.FOLD, null);
        table.settleChipPlans();
        assertThat(b.chips()).isEqualTo(1025);
        table.planChips(a.id(), 1, PlayerState.PlanAction.ADJUST, 2000);
        assertThat(a.chips()).isEqualTo(2000);
        assertThat(a.chipPlan()).isNull();
        assertThat(table.handNet(a)).isEqualTo(-25);
        table.start(a.id());
        assertThatThrownBy(() -> table.planChips(a.id(), 1, PlayerState.PlanAction.ADJUST, 2000))
                .isInstanceOf(IllegalStateException.class);
        assertThat(a.chipPlan()).isNull();
    }

    private PokerTable moneyTable() {
        return new PokerTable(UUID.randomUUID(), "资金测试", 6,
                10_000, 1_000, 2_000, 4_000, 10, 20, false);
    }
}
