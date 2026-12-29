package com.example.poker.service;

import com.example.poker.domain.ActionType;
import com.example.poker.domain.AiProfile;
import com.example.poker.domain.GamePhase;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class SqliteRecoveryTest {
    @TempDir Path dir;
    private final PokerSettings settings = new PokerSettings((Path) null);
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    private AccountService open() {
        return new AccountService(mapper, settings, dir.resolve("accounts.json"), dir.resolve("game.db"));
    }

    private TableService tables(AccountService accounts) {
        return new TableService(mock(SimpMessagingTemplate.class), settings, accounts);
    }

    @Test
    void savesScheduledAndLatePresetsWithoutChangingTheHandResult() {
        var service = tables(open());
        var host = service.create("Friends", "Alice", 2, false, 0);
        var id = host.table().id();
        var guest = service.join(id, "Bob");
        service.start(id, host.playerId(), host.reconnectToken());
        var adjust = com.example.poker.domain.PlayerState.PlanAction.ADJUST;
        service.planChips(id, host.playerId(), host.reconnectToken(), 1, adjust, 4000);
        var restored = tables(open());
        var end = restored.act(id, host.playerId(), host.reconnectToken(), ActionType.FOLD, null);
        assertThat(end.players().get(0).chips()).isEqualTo(4000);
        restored.planChips(id, guest.playerId(), guest.reconnectToken(), 1, adjust, 4000);
        var after = tables(open()).get(id, guest.playerId(), guest.reconnectToken());
        assertThat(after.players()).allSatisfy(p -> assertThat(p.chips()).isEqualTo(4000));
        assertThat(after.lastHand()).isEqualTo(end.lastHand());
    }

    @Test
    void sevenTwoTermsArePublicBeforeJoiningAndSurviveRestart() {
        var service = tables(open());
        var host = service.create("Friends", "Alice", null, null, 6, false, 0, null,
                true, 6, 2, null, true, null, true, true, null, 3, null);
        var restored = tables(open());
        var summary = restored.list().get(0);
        assertThat(summary.sevenTwoBB()).isEqualTo(3);
        assertThat(mapper.valueToTree(summary).path("sevenTwoBB").asInt()).isEqualTo(3);
        var view = restored.join(host.table().id(), "Bob").table();
        assertThat(view.sevenTwoBB()).isEqualTo(3);
        assertThat(view.runTwice()).isTrue();
        assertThat(view.squid()).isNotNull();
    }

    @Test
    void bombPotConfigurationAndFlopSurviveRestartWithoutASecondDebit() {
        var service = tables(open());
        var rule = new com.example.poker.domain.PokerTable.BombPot(1, 5);
        var host = service.create("Friends", "Alice", null, null, 6, false, 0, null,
                false, null, null, null, true, null, true, true, null, 0, rule);
        var id = host.table().id();
        assertThat(service.list().get(0).bombPot()).isEqualTo(rule);
        var guest = service.join(id, "Bob");
        var flop = service.start(id, host.playerId(), host.reconnectToken());
        var restored = tables(open()).get(id, guest.playerId(), guest.reconnectToken());
        assertThat(restored.bombHand()).isTrue();
        assertThat(restored.bombPot()).isEqualTo(rule);
        assertThat(restored.communityCards()).isEqualTo(flop.communityCards());
        assertThat(restored.pot()).isEqualTo(10 * restored.bigBlind());
        assertThat(restored.players()).allMatch(p -> p.streetBet() == 0 && p.handBet() == 5 * restored.bigBlind());
    }

    @Test
    void runVoteKeepsDeadlineAndPrivateResponsesAcrossRestart() {
        var service = tables(open());
        var a = service.create("Friends", "Alice", 2, false, 0);
        var id = a.table().id();
        var b = service.join(id, "Bob");
        service.start(id, a.playerId(), a.reconnectToken());
        service.act(id, a.playerId(), a.reconnectToken(), ActionType.ALL_IN, null);
        var vote = service.act(id, b.playerId(), b.reconnectToken(), ActionType.CALL, null).runVote();
        assertThat(vote.canVote()).isTrue();
        assertThatThrownBy(() -> service.vote(id, a.playerId(), b.reconnectToken(), 1, true))
                .hasMessageContaining("重连凭证无效");
        service.vote(id, a.playerId(), a.reconnectToken(), 1, true);
        var restored = tables(open());
        var mine = restored.get(id, a.playerId(), a.reconnectToken()).runVote();
        assertThat(mine.canVote()).isFalse();
        assertThat(mine.agreed()).isOne();
        assertThat(mine.deadline()).isEqualTo(vote.deadline());
        var end = restored.vote(id, b.playerId(), b.reconnectToken(), 1, true);
        assertThat(end.lastHand().boards()).hasSize(2);
        var again = tables(open()).get(id, a.playerId(), a.reconnectToken());
        assertThat(again.lastHand()).isEqualTo(end.lastHand());
        assertThat(again.players()).allSatisfy(p -> {
            assertThat(p.honors().allIns()).isOne();
            assertThat(p.honors().rivers()).isZero();
        });
        assertThat(again.runVote()).isNull();
    }

    @Test
    void cancellationSurvivesRecoveryAndOnlyTheOwnerCanManuallyStartTheSameHand() {
        var service = tables(open());
        var host = service.create("Friends", "Alice", 2, false, 0);
        var id = host.table().id();
        var owner = host.playerId();
        var token = host.reconnectToken();
        var guest = service.join(id, "Bob");
        service.cancelAutoStart(id, owner, token, 0);
        assertThat(service.start(id, owner, token).handNumber()).isZero();
        service.start(id, owner, token, 0L, true);
        service.act(id, owner, token, ActionType.FOLD, null);
        service.cancelAutoStart(id, owner, token, 1);

        var restored = tables(open());
        assertThat(restored.get(id, guest.playerId(), guest.reconnectToken()).autoStartCancelled()).isTrue();
        assertThat(restored.start(id, owner, token, 1L, false).handNumber()).isEqualTo(1);
        assertThat(restored.start(id, owner, token).handNumber()).isEqualTo(1);
        assertThatThrownBy(() -> restored.start(id, guest.playerId(), guest.reconnectToken(), 1L, true))
                .isInstanceOf(IllegalStateException.class);
        var next = restored.start(id, owner, token, 1L, true);
        assertThat(next.handNumber()).isEqualTo(2);
        assertThat(next.autoStartCancelled()).isFalse();
        assertThatThrownBy(() -> restored.cancelAutoStart(id, owner, token, 1))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void closesOnlyOptedInFriendTablesAtTwelveHoursAcrossRestart() {
        var service = tables(open());
        service.create("Timed", "Alice", 2, false, 0);
        var deadline = service.list().get(0).createdAt().plusSeconds(12 * 3600L);
        service.create("Keep", "Bob", null, null, 2, false, 0, 2000,
                false, null, null, null, true, null, false);
        service.create("AI", "Carol", 2, true, 1);
        var restored = tables(open());
        restored.expireTurns(deadline.minusNanos(1));
        assertThat(restored.adminList()).hasSize(3);
        restored.expireTurns(deadline);
        assertThat(restored.adminList()).extracting(row -> row.name()).containsExactlyInAnyOrder("Keep", "AI");
        restored.expireTurns(deadline.plusSeconds(86400));
        assertThat(tables(open()).adminList()).extracting(row -> row.name()).containsExactlyInAnyOrder("Keep", "AI");
    }

    @Test
    void letsTheFinalHandFinishBeforeSavingAndReleasingEverySeat() {
        var accounts = open();
        var service = tables(accounts);
        var alice = accounts.create("Alice");
        var bob = accounts.create("Bob");
        var carol = accounts.create("Carol");
        var host = service.create("Friends", "Alice", alice.accountId(), alice.accountToken(), 3, false, 0, 2000);
        var id = host.table().id();
        service.join(id, "Bob", bob.accountId(), bob.accountToken(), 2000);
        service.join(id, "Carol", carol.accountId(), carol.accountToken(), 2000);
        service.start(id, host.playerId(), host.reconnectToken());
        var deadline = service.list().get(0).createdAt().plusSeconds(12 * 3600L);
        service.expireTurns(deadline);
        assertThat(service.list()).hasSize(1);
        service.expireTurns(deadline.plusSeconds(60));
        assertThat(service.list()).isEmpty();
        for (var player : accounts.adminList()) assertThat(service.accountTableId(player.id())).isEmpty();
        var saved = open();
        assertThat(tables(saved).list()).isEmpty();
        assertThat(saved.adminList()).allMatch(player -> player.hands() == 1);
        assertThat(saved.adminList().stream().mapToInt(player -> player.chips()).sum()).isEqualTo(30_000);
    }

    @Test
    void guestsAndReconnectedPlayersShareClassicModeWithSquidEnabled() {
        var service = tables(open());
        var host = service.create("Classic", "Alex", null, null, 2, false, 0, 2000,
                true, 6, 2, null, false);
        var id = host.table().id();
        var guest = service.join(id, "Bob", null, null, 2000);
        assertThat(guest.table().enhancedAnimations()).isFalse();
        assertThat(guest.table().squid().enabled()).isTrue();
        var restored = tables(open()).get(id, guest.playerId(), guest.reconnectToken());
        assertThat(restored.enhancedAnimations()).isFalse();
        assertThat(restored.squid().markerTotal()).isEqualTo(6);
    }

    @Test
    void importsOnceResumesMidHandAndSettlesExactlyOnce() throws Exception {
        Path json = dir.resolve("accounts.json");
        var legacy = new AccountService(mapper, settings, json);
        var alice = legacy.create("Alice");
        var original = Files.readAllBytes(json);
        var accounts = open();
        assertThat(accounts.login("Alice", alice.loginCode()).accountId()).isEqualTo(alice.accountId());
        var bob = accounts.create("Bob");
        var first = tables(accounts);
        var a = first.create("Recovery", "Alice", alice.accountId(), alice.accountToken(), 2, false, 0, 2000);
        var id = a.table().id();
        var b = first.join(id, "Bob", bob.accountId(), bob.accountToken(), 2000);
        first.start(id, a.playerId(), a.reconnectToken());
        first.act(id, a.playerId(), a.reconnectToken(), ActionType.CALL, null);
        var flop = first.act(id, b.playerId(), b.reconnectToken(), ActionType.CHECK, null);
        assertThat(flop.phase()).isEqualTo(GamePhase.FLOP);
        var second = tables(open());
        var recovered = second.accountSeat(bob.accountId(), bob.accountToken()).orElseThrow();
        assertThat(recovered.table()).usingRecursiveComparison().ignoringFields("serverTime").isEqualTo(flop);
        assertThatThrownBy(() -> second.create("Other", "Bob", bob.accountId(), bob.accountToken(),
                2, false, 0, 2000)).hasMessageContaining("保留座位");
        second.act(id, b.playerId(), b.reconnectToken(), ActionType.CHECK, null);
        var turn = second.act(id, a.playerId(), a.reconnectToken(), ActionType.CHECK, null);
        assertThat(turn.communityCards()).hasSize(4).startsWith(flop.communityCards().toArray(String[]::new));
        second.act(id, b.playerId(), b.reconnectToken(), ActionType.FOLD, null);
        var third = tables(open());
        assertThat(third.get(id, a.playerId(), a.reconnectToken()).phase()).isEqualTo(GamePhase.SHOWDOWN);
        var review = third.get(id, a.playerId(), a.reconnectToken()).lastHand();
        assertThat(review.handNumber()).isOne();
        assertThat(review.pot()).isEqualTo(40);
        assertThat(review.events()).extracting("text").containsExactly(
                "Alice 小盲 10", "Bob 大盲 20", "Alice 跟注 10", "Bob 过牌",
                String.join(" ", flop.communityCards()), "Bob 过牌", "Alice 过牌",
                String.join(" ", turn.communityCards()), "Bob 弃牌");
        assertThat(review.result()).contains("Alice 赢得 40");
        third.leave(id, a.playerId(), a.reconnectToken());
        third.leave(id, b.playerId(), b.reconnectToken());
        var saved = open();
        assertThat(tables(saved).adminList()).isEmpty();
        var profile = saved.profile(alice.accountId(), alice.accountToken());
        assertThat(profile.chips()).isEqualTo(10020);
        assertThat(profile.overall().hands()).isOne();
        assertThat(saved.profile(bob.accountId(), bob.accountToken()).chips()).isEqualTo(9980);
        assertThat(Files.readAllBytes(json)).isEqualTo(original);
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("game.db"));
             var query = db.createStatement();
             var rows = query.executeQuery("SELECT count(*),sum(delta) FROM chip_ledger WHERE table_id IS NOT NULL")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getInt(1)).isEqualTo(2);
            assertThat(rows.getInt(2)).isZero();
        }
        saved.adminDelete(alice.accountId());
        assertThat(open().adminList()).hasSize(1);
    }

    @Test
    void failedSnapshotRollsBackLedgerBalancesAndPlayableState() throws Exception {
        var accounts = open();
        var alice = accounts.create("Alice");
        var service = tables(accounts);
        var a = service.create("Training", "Alice", alice.accountId(), alice.accountToken(), 2, true, 1, 2000);
        var id = a.table().id();
        var start = service.start(id, a.playerId(), a.reconnectToken());
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("game.db"));
             var sql = db.createStatement()) {
            sql.executeUpdate("CREATE TRIGGER stop_write BEFORE INSERT ON active_tables "
                    + "BEGIN SELECT RAISE(ABORT, 'simulated failure'); END");
            assertThatThrownBy(() -> service.act(id, a.playerId(), a.reconnectToken(), ActionType.FOLD, null))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(service.get(id, a.playerId(), a.reconnectToken()).version()).isEqualTo(start.version());
            assertThat(open().profile(alice.accountId(), alice.accountToken()).overall().hands()).isZero();
            try (var rows = sql.executeQuery("SELECT count(*) FROM chip_ledger WHERE table_id IS NOT NULL")) {
                assertThat(rows.getInt(1)).isZero();
            }
            sql.executeUpdate("DROP TRIGGER stop_write");
        }
        service.act(id, a.playerId(), a.reconnectToken(), ActionType.FOLD, null);
        assertThat(open().profile(alice.accountId(), alice.accountToken()).overall().hands()).isOne();
        tables(open()).delete(id);
        assertThat(tables(open()).adminList()).isEmpty();
    }

    @Test
    void restoresPaidPenaltyAndRefilledStackWithoutChargingTwice() {
        var accounts = open();
        var alice = accounts.create("Alice");
        var bob = accounts.create("Bob");
        var game = tables(accounts);
        var a = game.create("Squid", "Alice", alice.accountId(), alice.accountToken(),
                2, false, 0, 2000, true, 2, 50);
        var id = a.table().id();
        var b = game.join(id, "Bob", bob.accountId(), bob.accountToken(), 1000);
        game.start(id, a.playerId(), a.reconnectToken());
        game.act(id, a.playerId(), a.reconnectToken(), ActionType.CALL, null);
        game.act(id, b.playerId(), b.reconnectToken(), ActionType.FOLD, null);
        game = tables(open());
        game.start(id, a.playerId(), a.reconnectToken());
        game.act(id, b.playerId(), b.reconnectToken(), ActionType.FOLD, null);
        var after = tables(open());
        var bill = after.get(id, b.playerId(), b.reconnectToken()).squid().settlements().get(0);
        assertThat(bill.outstanding()).isZero();
        assertThat(bill.paid()).isEqualTo(1000);
        var restored = after.get(id, b.playerId(), b.reconnectToken());
        var payer = restored.players().stream().filter(p -> p.id().equals(b.playerId())).findFirst().orElseThrow();
        assertThat(payer.chips()).isEqualTo(restored.minBuyIn());
        assertThat(payer.buyIn()).isEqualTo(2030);
        after.leave(id, b.playerId(), b.reconnectToken());
        var result = open();
        assertThat(result.profile(alice.accountId(), alice.accountToken()).chips()).isEqualTo(11030);
        assertThat(result.profile(bob.accountId(), bob.accountToken()).chips()).isEqualTo(8970);
        assertThat(tables(result).accountTableId(bob.accountId())).isEmpty();
    }

    @Test
    void rejectsUnreadableLegacyDataAndRetriesAfterRepair() throws Exception {
        var file = dir.resolve("accounts.json");
        Files.writeString(file, "broken");
        assertThatThrownBy(this::open).isInstanceOf(IllegalStateException.class);
        Files.writeString(file, "{}");
        assertThatThrownBy(this::open).isInstanceOf(IllegalStateException.class);
        Files.delete(file);
        var legacy = new AccountService(mapper, settings, file);
        legacy.create("Repaired");
        assertThat(open().adminList()).hasSize(1);
    }

    @Test
    void resumesAThinkingOpponentAfterRestartAndPreservesTheActionOnReload() {
        var first = tables(open());
        var profile = new AiProfile(AiProfile.Level.ADVANCED, AiProfile.Style.MIXED);
        var host = first.create("AI", "Alice", null, null, 4, true, 3, null, false, null, null, profile);
        var id = host.table().id();
        var started = first.start(id, host.playerId(), host.reconnectToken());
        var resumed = tables(open());
        resumed.expireTurns(java.time.Instant.ofEpochMilli(started.actionDeadline()));
        var next = resumed.get(id, host.playerId(), host.reconnectToken());
        assertThat(next.version()).isEqualTo(started.version() + 1);
        assertThat(next.lastAiAction()).isNotNull();
        var restored = tables(open()).get(id, host.playerId(), host.reconnectToken());
        assertThat(restored.enhancedAnimations()).isTrue();
        assertThat(restored.aiProfile()).isEqualTo(profile);
        assertThat(restored.players()).filteredOn(player -> player.ai()).extracting("aiStyle")
                .containsExactly(AiProfile.Style.TIGHT, AiProfile.Style.AGGRESSIVE, AiProfile.Style.BALANCED);
        assertThat(restored.lastAiAction()).isEqualTo(next.lastAiAction());
        assertThat(restored.players()).isEqualTo(next.players());
        assertThat(restored.version()).isEqualTo(next.version());
    }

    @Test
    void restoresTournamentWithoutTouchingFriendBalanceOrGivingAdvice() {
        var accounts = open();
        var alice = accounts.create("Alice");
        var first = tables(accounts);
        var a = first.create("Race", "Alice", alice.accountId(), alice.accountToken(), 2, true, 1, null,
                false, null, null, null, true, com.example.poker.domain.Tournament.Format.MAIN);
        var id = a.table().id();
        var active = first.start(id, a.playerId(), a.reconnectToken());
        assertThat(active.pot()).isEqualTo(500);
        assertThat(first.advice(id, a.playerId(), a.reconnectToken()).available()).isFalse();
        var second = tables(open());
        var restored = second.accountSeat(alice.accountId(), alice.accountToken()).orElseThrow();
        assertThat(restored.table()).usingRecursiveComparison().ignoringFields("serverTime").isEqualTo(active);
        second.act(id, a.playerId(), a.reconnectToken(), ActionType.FOLD, null);
        var third = tables(open());
        var result = third.get(id, a.playerId(), a.reconnectToken());
        assertThat(result.tournament().highlights()).hasSize(1);
        assertThat(result.tournament().places()).isEmpty();
        assertThat(result.players().get(0).form().folds()).isOne();
        assertThat(result.players().get(0).walletChips()).isNull();
        assertThat(result.players().get(0).chips()).isEqualTo(59900);
        assertThat(result.players().get(1).chips()).isEqualTo(60100);
        third.leave(id, a.playerId(), a.reconnectToken());
        var saved = open();
        assertThat(tables(saved).adminList()).isEmpty();
        var profile = saved.profile(alice.accountId(), alice.accountToken());
        assertThat(profile.chips()).isEqualTo(10000);
        assertThat(profile.aiChips()).isEqualTo(8000);
        assertThat(profile.overall().hands()).isZero();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true,false})
    void pausesAndRestoresLargeFieldWithEitherAccountStore(boolean sqlite) {
        java.util.function.Supplier<AccountService> reopen = () -> sqlite ? open() :
                new AccountService(mapper, settings, dir.resolve("accounts.json"));
        var accounts = reopen.get();
        var a = accounts.create("Alice");
        var service = tables(accounts);
        var session = service.create("Large", "Alice", a.accountId(), a.accountToken(), 9, true, 8, null,
                false, null, null, null, true, com.example.poker.domain.Tournament.Format.MAIN_900);
        var id = session.table().id();
        var viewer = session.playerId();
        var token = session.reconnectToken();
        var active = service.start(id, viewer, token);
        assertThat(active.players()).hasSize(9);
        assertThatThrownBy(() -> service.pause(id, viewer, java.util.UUID.randomUUID(), true))
                .isInstanceOf(com.example.poker.domain.TableAccessException.class);
        var paused = service.pause(id, viewer, token, true);
        assertThat(paused.tournament().paused()).isTrue();
        assertThat(paused.actionDeadline()).isZero();
        assertThat(paused.players()).noneMatch(p -> p.currentTurn());
        assertThatThrownBy(() -> service.act(id, viewer, token, ActionType.FOLD, null))
                .hasMessageContaining("继续比赛");
        service.expireTurns(java.time.Instant.now().plusSeconds(86400));
        var restored = tables(reopen.get());
        restored.expireTurns(java.time.Instant.now().plusSeconds(86400));
        var seat = restored.accountSeat(a.accountId(), a.accountToken()).orElseThrow();
        assertThat(seat.table()).usingRecursiveComparison().ignoringFields("serverTime").isEqualTo(paused);
        var running = restored.pause(id, viewer, token, false);
        assertThat(running.actionDeadline()).isPositive();
        assertThat(running.players()).isEqualTo(active.players());
        for (int i=0; i<60 && running.phase()!=GamePhase.SHOWDOWN; i++) {
            if (running.players().get(0).currentTurn()) {
                running = restored.act(id, viewer, token, ActionType.FOLD, null);
                assertThat(running.tournament().fastForward()).isTrue();
            } else {
                restored.expireTurns(java.time.Instant.now().plusSeconds(60));
                running = restored.get(id, viewer, token);
            }
        }
        assertThat(running.phase()).isEqualTo(GamePhase.SHOWDOWN);
        var saved = restored.pause(id, viewer, token, true);
        var tomorrow = tables(reopen.get());
        assertThat(tomorrow.get(id, viewer, token).tournament()).isEqualTo(saved.tournament());
        assertThatThrownBy(() -> tomorrow.start(id, viewer, token)).hasMessageContaining("继续比赛");
        tomorrow.pause(id, viewer, token, false);
        var next = tomorrow.start(id, viewer, token);
        assertThat(next.tournament().fastForward()).isFalse();
        assertThat(next.tournament().alive()).isEqualTo(saved.tournament().alive());
        assertThat(next.handNumber()).isEqualTo(2);
        tomorrow.delete(id);
        var after = reopen.get();
        assertThat(tables(after).adminList()).isEmpty();
        assertThat(after.profile(a.accountId(), a.accountToken()).chips()).isEqualTo(10000);
        assertThat(after.profile(a.accountId(), a.accountToken()).aiChips()).isEqualTo(8000);
    }
}
