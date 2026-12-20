package com.example.poker.service;

import com.example.poker.domain.ActionType;
import com.example.poker.dto.AccountViews;
import com.example.poker.dto.TableViews;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 账号余额的落盘时机：
 * 手牌进行中 totalChips 不含已投入底池的筹码，此时落盘会在服务重启（牌局随内存丢失）
 * 时把账号锁死在「手牌中途」的数值，投进底池的钱既不在账号也不在牌局。
 * 所以余额只在两局之间（SHOWDOWN / WAITING）同步，崩溃时最多回退到上一手结束的快照。
 */
class TableServiceAccountSyncTest {
    @TempDir Path directory;

    @Test
    void doesNotPersistTheBalanceMidHandButSettlesItAtShowdown() {
        PokerSettings settings = new PokerSettings((Path) null);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        Path file = directory.resolve("accounts.json");
        AccountService accounts = new AccountService(mapper, settings, file);
        AccountViews.AccountSession carol = accounts.create("Carol");
        TableService service = new TableService(mock(SimpMessagingTemplate.class), settings, accounts);

        TableViews.SessionView host = service.create("同步桌", "Host", 3, false, 0);
        UUID id = host.table().id();
        TableViews.SessionView bob = service.join(id, "Bob");
        TableViews.SessionView carolSeat = service.join(id, "Carol",
                carol.accountId(), carol.accountToken(), 2_000);
        Map<UUID, TableViews.SessionView> byPlayer = Map.of(
                host.playerId(), host, bob.playerId(), bob, carolSeat.playerId(), carolSeat);

        service.start(id, host.playerId(), host.reconnectToken());

        // 手牌中途：第一位行动者弃牌，3 人剩 2，手牌仍在 PRE_FLOP。
        // Carol 已交 20 大盲（总额降到 9,980），但这个中间值不能落盘。
        foldCurrent(service, id, host, byPlayer);
        assertThat(reloadChips(mapper, settings, file, carol)).isEqualTo(10_000);

        // 第二位行动者弃牌 → Carol 无人争抢获胜 → SHOWDOWN，此时才把最终余额落盘。
        // Carol 2000 - 20（大盲）+ 30（底池）= 2010，总额 10,010。
        foldCurrent(service, id, host, byPlayer);
        assertThat(reloadChips(mapper, settings, file, carol)).isEqualTo(10_010);
    }

    @Test
    void leavingDebtorUpdatesBothAccountsAndTheSameHandOnDisk() {
        var settings = new PokerSettings((Path) null);
        var mapper = new ObjectMapper().findAndRegisterModules();
        Path file = directory.resolve("settlement.json");
        var accounts = new AccountService(mapper, settings, file);
        var alice = accounts.create("Alice");
        var bob = accounts.create("Bob");
        var service = new TableService(mock(SimpMessagingTemplate.class), settings, accounts);
        var a = service.create("Squid", "Alice", alice.accountId(), alice.accountToken(),
                2, false, 0, 2000, true, 2, 50);
        var id = a.table().id();
        var b = service.join(id, "Bob", bob.accountId(), bob.accountToken(), 1000);
        for (int hand = 0; hand < 2; hand++) {
            service.start(id, a.playerId(), a.reconnectToken());
            if (service.get(id, a.playerId(), a.reconnectToken()).players().stream()
                    .anyMatch(p -> p.id().equals(a.playerId()) && p.currentTurn()))
                service.act(id, a.playerId(), a.reconnectToken(), ActionType.CALL, null);
            service.act(id, b.playerId(), b.reconnectToken(), ActionType.FOLD, null);
        }
        assertThat(reloadChips(mapper, settings, file, bob)).isEqualTo(9000);
        service.leave(id, b.playerId(), b.reconnectToken());
        var saved = new AccountService(mapper, settings, file);
        var winner = saved.profile(alice.accountId(), alice.accountToken());
        var debtor = saved.profile(bob.accountId(), bob.accountToken());
        assertThat(winner.chips()).isEqualTo(11030);
        assertThat(debtor.chips()).isEqualTo(8970);
        for (var profile : java.util.List.of(winner, debtor)) {
            assertThat(profile.overall().hands()).isEqualTo(2);
            assertThat(profile.overall().netChips()).isEqualTo(profile.chips() - 10000);
        }
    }

    @Test
    void concurrentCreatesClaimOneSeatAndReleaseOnFailureDeleteAndLeave() throws Exception {
        var settings = new PokerSettings((Path) null);
        var accounts = new AccountService(new ObjectMapper(), settings, (Path) null);
        var user = accounts.create("Alice");
        var service = new TableService(mock(SimpMessagingTemplate.class), settings, accounts);
        var host = service.create("Other", "Other", 2, false, 0);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.join(host.table().id(),
                "Alice", user.accountId(), user.accountToken(), 1)).isInstanceOf(IllegalArgumentException.class);
        var pool = Executors.newFixedThreadPool(8);
        var gate = new CountDownLatch(1);
        try {
            var attempts = java.util.stream.IntStream.range(0, 8).mapToObj(i -> pool.submit(() -> {
                gate.await();
                try {
                    service.create("T" + i, "Alice", user.accountId(), user.accountToken(), 2, false, 0, 2000);
                    return 1;
                } catch (IllegalStateException conflict) {
                    assertThat(conflict).hasMessageContaining("保留座位");
                    return 0;
                }
            })).toList();
            gate.countDown();
            int accepted = 0;
            for (var attempt : attempts) accepted += attempt.get(5, TimeUnit.SECONDS);
            assertThat(accepted).isOne();
        } finally {
            pool.shutdownNow();
        }
        service.delete(service.accountTableId(user.accountId()).orElseThrow());
        var joined = service.join(host.table().id(), "Alice", user.accountId(), user.accountToken(), 2000);
        service.leave(host.table().id(), joined.playerId(), joined.reconnectToken());
        assertThat(service.accountTableId(user.accountId())).isEmpty();
    }

    @Test
    void failedBatchWriteLeavesBothBalancesUnchangedAndCanBeRetried() throws Exception {
        var settings = new PokerSettings((Path) null);
        var mapper = new ObjectMapper().findAndRegisterModules();
        var file = directory.resolve("batch.json");
        var accounts = new AccountService(mapper, settings, file);
        var a = accounts.create("Alice");
        var b = accounts.create("Bob");
        var updates = java.util.List.of(new AccountService.SeatUpdate(a.accountId(), 11000, null),
                new AccountService.SeatUpdate(b.accountId(), 9000, null));
        var blocker = java.nio.file.Files.createDirectory(directory.resolve("batch.json.tmp"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> accounts.saveSeats(updates))
                .isInstanceOf(IllegalStateException.class);
        for (var user : java.util.List.of(a, b)) {
            assertThat(accounts.profile(user.accountId(), user.accountToken()).chips()).isEqualTo(10000);
            assertThat(reloadChips(mapper, settings, file, user)).isEqualTo(10000);
        }
        java.nio.file.Files.delete(blocker);
        accounts.saveSeats(updates);
        assertThat(reloadChips(mapper, settings, file, a)).isEqualTo(11000);
        assertThat(reloadChips(mapper, settings, file, b)).isEqualTo(9000);
    }

    private void foldCurrent(TableService service, UUID id, TableViews.SessionView viewer,
                             Map<UUID, TableViews.SessionView> byPlayer) {
        TableViews.PlayerView current = service.get(id, viewer.playerId(), viewer.reconnectToken())
                .players().stream().filter(player -> player.currentTurn()).findFirst().orElseThrow();
        TableViews.SessionView seat = byPlayer.get(current.id());
        service.act(id, seat.playerId(), seat.reconnectToken(), ActionType.FOLD, null);
    }

    private int reloadChips(ObjectMapper mapper, PokerSettings settings, Path file,
                            AccountViews.AccountSession account) {
        return new AccountService(mapper, settings, file)
                .profile(account.accountId(), account.accountToken()).chips();
    }
}
