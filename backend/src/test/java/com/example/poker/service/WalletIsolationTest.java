package com.example.poker.service;

import com.example.poker.domain.ActionType;
import com.example.poker.domain.PokerTable;
import com.example.poker.domain.Tournament;
import com.example.poker.dto.AccountViews;
import com.example.poker.dto.TableViews;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class WalletIsolationTest {
    @TempDir Path dir;
    final PokerSettings settings = new PokerSettings((Path)null);
    final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private AccountService open(boolean sqlite) {
        return new AccountService(mapper, settings, dir.resolve("accounts.json"), sqlite ? dir.resolve("game.db") : null);
    }
    private TableService tables(AccountService accounts) {
        return new TableService(mock(SimpMessagingTemplate.class), settings, accounts);
    }
    private AccountViews.Profile profile(AccountService service, AccountViews.AccountSession account) {
        return service.profile(account.accountId(), account.accountToken());
    }
    private TableViews.SessionView tournament(TableService game, AccountViews.AccountSession alice) {
        return game.create("Race","Alice",alice.accountId(),alice.accountToken(),2,true,1,null,
                false,null,null,null,true,Tournament.Format.TURBO);
    }

    @ParameterizedTest
    @ValueSource(booleans={false,true})
    void ordinaryAiAndTournamentUseAiWalletButFriendDoesNot(boolean sqlite) {
        var accounts = open(sqlite);
        var alice = accounts.create("Alice");
        assertThat(alice.profile().chips()).isEqualTo(10000);
        assertThat(alice.profile().aiChips()).isEqualTo(10000);
        var game = tables(accounts);
        var a = game.create("Friend","Alice",alice.accountId(),alice.accountToken(),2,false,0,2000);
        var b = game.join(a.table().id(),"Bob");
        game.start(a.table().id(),a.playerId(),a.reconnectToken());
        game.act(a.table().id(),a.playerId(),a.reconnectToken(),ActionType.FOLD,null);
        game.leave(a.table().id(),a.playerId(),a.reconnectToken());
        game.leave(a.table().id(),b.playerId(),b.reconnectToken());
        assertThat(profile(accounts,alice).chips()).isEqualTo(9990);
        assertThat(profile(accounts,alice).aiChips()).isEqualTo(10000);
        a = game.create("AI","Alice",alice.accountId(),alice.accountToken(),2,true,1,2000);
        assertThat(a.table().players().get(0).goldChips()).isEqualTo(10000);
        game.start(a.table().id(),a.playerId(),a.reconnectToken());
        game.act(a.table().id(),a.playerId(),a.reconnectToken(),ActionType.FOLD,null);
        game.leave(a.table().id(),a.playerId(),a.reconnectToken());
        assertThat(profile(open(sqlite),alice).chips()).isEqualTo(9990);
        assertThat(profile(open(sqlite),alice).aiChips()).isEqualTo(9990);

        a = tournament(game,alice);
        assertThat(a.table().tournament().entryFee()).isEqualTo(2000);
        assertThat(a.table().players().get(0).chips()).isEqualTo(3000);
        assertThat(profile(accounts,alice).aiChips()).isEqualTo(7990);
        var reopened = open(sqlite);
        var restored = tables(reopened);
        assertThat(profile(reopened,alice).aiChips()).isEqualTo(7990);
        restored.start(a.table().id(),a.playerId(),a.reconnectToken());
        restored.act(a.table().id(),a.playerId(),a.reconnectToken(),ActionType.FOLD,null);
        restored.leave(a.table().id(),a.playerId(),a.reconnectToken());
        assertThat(profile(open(sqlite),alice).aiChips()).isEqualTo(7990);
        assertThat(profile(open(sqlite),alice).chips()).isEqualTo(9990);
    }

    @ParameterizedTest
    @ValueSource(booleans={false,true})
    void prizeIsAppliedOnceAlongWithCheckpoint(boolean sqlite) throws Exception {
        var accounts = open(sqlite);
        var alice = accounts.create("Alice");
        var a = tournament(tables(accounts),alice);
        // Make a terminal rank fixture without depending on random deals. TournamentTest checks real ranks.
        var checkpoint = accounts.checkpoint(a.table().id());
        var field = PokerTable.class.getDeclaredField("tournament");
        field.setAccessible(true);
        var race = field.get(checkpoint);
        var prize = Tournament.class.getDeclaredField("reward");
        prize.setAccessible(true);
        prize.set(race, 4000);
        accounts.saveSeats(List.of(), checkpoint, false);
        assertThat(profile(accounts,alice).aiChips()).isEqualTo(12000);
        accounts = open(sqlite);
        checkpoint = accounts.checkpoint(a.table().id());
        accounts.saveSeats(List.of(), checkpoint, false);
        accounts.saveSeats(List.of(), checkpoint, true);
        var saved = profile(open(sqlite),alice);
        assertThat(saved.aiChips()).isEqualTo(12000);
        assertThat(saved.chips()).isEqualTo(10000);
    }

    @ParameterizedTest
    @ValueSource(booleans={false,true})
    void insufficientAiBalanceDoesNotReserveSeatOrChargeFriendWallet(boolean sqlite) {
        var accounts = open(sqlite);
        var alice = accounts.create("Alice");
        accounts.saveSeats(List.of(new AccountService.SeatUpdate(alice.accountId(),1999,null,true)));
        var game = tables(accounts);
        assertThatThrownBy(() -> tournament(game,alice)).hasMessageContaining("AI 金币不足");
        assertThat(game.accountTableId(alice.accountId())).isEmpty();
        assertThat(profile(accounts,alice).aiChips()).isEqualTo(1999);
        assertThat(profile(accounts,alice).chips()).isEqualTo(10000);
    }

    @Test
    void staleOrMissingEntryFeeDoesNotChargeAccount() {
        var accounts = open(true);
        var alice = accounts.create("Alice");
        var game = tables(accounts);
        var controller = new com.example.poker.controller.TableController(game);
        var request = new com.example.poker.dto.Requests.CreateTable("Race","Alice",alice.accountId(),alice.accountToken(),
                2,true,1,null,false,null,null,null,true,Tournament.Format.TURBO,true,true,null,null,null);
        assertThatThrownBy(() -> controller.create(request)).hasMessageContaining("刷新页面");
        assertThatThrownBy(() -> game.create("Race","Alice",alice.accountId(),alice.accountToken(),2,true,1,null,
                false,null,null,null,true,Tournament.Format.TURBO,true,true,1234)).hasMessageContaining("报名费已变更");
        assertThat(game.accountTableId(alice.accountId())).isEmpty();
        assertThat(profile(accounts,alice).aiChips()).isEqualTo(10000);
    }

    private void stripLegacyAccount(boolean sqlite) throws Exception {
        if (sqlite) {
            try (var db = DriverManager.getConnection("jdbc:sqlite:"+dir.resolve("game.db")); var sql = db.createStatement()) {
                ObjectNode data;
                try(var row = sql.executeQuery("SELECT data FROM accounts")) {
                    assertThat(row.next()).isTrue(); data = (ObjectNode) mapper.readTree(row.getString(1));
                }
                data.remove(List.of("aiChips","tournamentEvents"));
                try(var update = db.prepareStatement("UPDATE accounts SET data=?")) {
                    update.setString(1, data.toString()); update.executeUpdate();
                }
                sql.executeUpdate("DROP TABLE wallet_events");
                sql.executeUpdate("ALTER TABLE chip_ledger DROP COLUMN wallet");
                sql.executeUpdate("PRAGMA user_version=1");
            }
        } else {
            var path = dir.resolve("accounts.json");
            var json = (ObjectNode)mapper.readTree(Files.readString(path));
            json.put("version",2);
            ((ObjectNode)json.get("accounts").get(0)).remove(List.of("aiChips","tournamentEvents"));
            Files.writeString(path,json.toString());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans={false,true})
    void v2AccountMigrationIsStableAndPreservesFriendBalance(boolean sqlite) throws Exception {
        var old = open(sqlite);
        var alice = old.create("Alice");
        old.updateBalance(alice.accountId(),4321);
        stripLegacyAccount(sqlite);
        var migrated = profile(open(sqlite),alice);
        assertThat(migrated.chips()).isEqualTo(4321);
        assertThat(migrated.aiChips()).isEqualTo(10000);
        assertThat(profile(open(sqlite),alice).aiChips()).isEqualTo(10000);
    }

    @Test
    void restoresLegacyActiveOrdinaryAiTableWithoutMovingFriendBalance() throws Exception {
        var old = open(true);
        var alice = old.create("Alice");
        old.updateBalance(alice.accountId(),4321);
        old.saveSeats(List.of(new AccountService.SeatUpdate(alice.accountId(),4321,null,true)));
        var game = tables(old);
        var a = game.create("AI","Alice",alice.accountId(),alice.accountToken(),2,true,1,2000);
        stripLegacyAccount(true);
        var next = open(true);
        assertThat(profile(next,alice).aiChips()).isEqualTo(4321);
        var restored = tables(next);
        restored.start(a.table().id(),a.playerId(),a.reconnectToken());
        restored.act(a.table().id(),a.playerId(),a.reconnectToken(),ActionType.FOLD,null);
        assertThat(profile(open(true),alice).chips()).isEqualTo(4321);
        assertThat(profile(open(true),alice).aiChips()).isEqualTo(4311);
    }

    @ParameterizedTest
    @ValueSource(booleans={false,true})
    void legacyTournamentRemainsFreeOnRestart(boolean sqlite) throws Exception {
        var old = open(sqlite);
        var alice = old.create("Alice");
        var a = tournament(tables(old),alice);
        // Simulate an existing pre-upgrade free tournament by removing newly added checkpoint fields.
        var dbPath = dir.resolve(sqlite ? "game.db" : "accounts.json.tournaments.db");
        try (var db = DriverManager.getConnection("jdbc:sqlite:"+dbPath); var sql = db.createStatement()) {
            ObjectNode data;
            try (var row = sql.executeQuery("SELECT data FROM active_tables")) {
                assertThat(row.next()).isTrue(); data = (ObjectNode)mapper.readTree(row.getString(1));
            }
            ((ObjectNode)data.get("tournament")).remove(List.of("walletAccount","walletPlayer","entryFee","entrants","reward"));
            try (var update = db.prepareStatement("UPDATE active_tables SET data=?")) {
                update.setString(1,data.toString()); update.executeUpdate();
            }
        }
        stripLegacyAccount(sqlite);
        var next = open(sqlite);
        var game = tables(next);
        assertThat(game.get(a.table().id(),a.playerId(),a.reconnectToken()).tournament().entryFee()).isZero();
        assertThat(profile(next,alice).aiChips()).isEqualTo(10000);
        game.start(a.table().id(),a.playerId(),a.reconnectToken());
        game.act(a.table().id(),a.playerId(),a.reconnectToken(),ActionType.FOLD,null);
        game.leave(a.table().id(),a.playerId(),a.reconnectToken());
        assertThat(profile(open(sqlite),alice).aiChips()).isEqualTo(10000);
    }

    @Test
    void jsonJournalReplaysUnappliedPrizeAndDuplicateEntryAtRestart() throws Exception {
        var old = open(false);
        var alice = old.create("Alice");
        var a = tournament(tables(old),alice);
        var prize = new AccountService.WalletEvent(a.table().id()+":PRIZE",alice.accountId(),4000);
        var entry = new AccountService.WalletEvent(a.table().id()+":ENTRY",alice.accountId(),-2000);
        // This simulates a committed sidecar event with the account JSON write interrupted.
        var journal = new GameStore(dir.resolve("accounts.json.tournaments.db"),java.util.Map::of);
        journal.save(null,old.checkpoint(a.table().id()),false,List.of(entry,prize));
        var reopened = open(false);
        assertThat(profile(reopened,alice).aiChips()).isEqualTo(12000);
        assertThat(journal.pendingEvents()).isEmpty();
        // A crash after JSON commit but before journal acknowledgement is also harmless.
        journal.save(null,old.checkpoint(a.table().id()),false,List.of(entry,prize));
        assertThat(profile(open(false),alice).aiChips()).isEqualTo(12000);
    }
}
