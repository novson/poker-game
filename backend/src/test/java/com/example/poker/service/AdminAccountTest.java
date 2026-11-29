package com.example.poker.service;

import com.example.poker.controller.AdminController;
import com.example.poker.dto.AccountViews;
import com.example.poker.dto.Requests;
import com.example.poker.dto.TableViews;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AdminAccountTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void requiresTheAdminTokenForEveryAccountOperation() {
        PokerSettings settings = new PokerSettings((Path) null);
        AccountService accounts = new AccountService(new ObjectMapper().findAndRegisterModules(),
                settings, temporaryDirectory.resolve("admin-token.json"));
        TableService tables = new TableService(mock(SimpMessagingTemplate.class), settings, accounts);
        AdminController controller = new AdminController(tables, accounts, "secret");
        AccountViews.AccountSession session = accounts.create("Guarded");

        assertThatThrownBy(() -> controller.accounts("wrong"))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.accounts(null))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.deleteAccount("wrong", session.accountId()))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> controller.updateAllChips("wrong", new Requests.AdminSetAllChips(1)))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(controller.accounts("secret")).hasSize(1);
    }

    @Test
    void refusesToDeleteAnAccountThatIsStillSeated() {
        PokerSettings settings = new PokerSettings((Path) null);
        AccountService accounts = new AccountService(new ObjectMapper().findAndRegisterModules(),
                settings, temporaryDirectory.resolve("seated-admin.json"));
        TableService tables = new TableService(mock(SimpMessagingTemplate.class), settings, accounts);
        AdminController controller = new AdminController(tables, accounts, "secret");
        AccountViews.AccountSession account = accounts.create("Seated");

        assertThat(tables.accountTableId(account.accountId())).isEmpty();

        TableViews.SessionView session = tables.create("私人训练", "ignored",
                account.accountId(), account.accountToken(), 2, true, 1, 2_000);
        assertThat(tables.accountTableId(account.accountId())).contains(session.table().id());

        assertThatThrownBy(() -> controller.deleteAccount("secret", account.accountId()))
                .hasMessageContaining("仍在牌桌");
        assertThat(accounts.adminList()).hasSize(1);

        tables.delete(session.table().id());
        controller.deleteAccount("secret", account.accountId());
        assertThat(accounts.adminList()).isEmpty();
    }

    @Test
    void adminUpdateAppliesPartialChangesAndReturnsThePlainLoginCode() {
        PokerSettings settings = new PokerSettings((Path) null);
        AccountService accounts = new AccountService(new ObjectMapper().findAndRegisterModules(),
                settings, temporaryDirectory.resolve("admin-update.json"));
        TableService tables = new TableService(mock(SimpMessagingTemplate.class), settings, accounts);
        AdminController controller = new AdminController(tables, accounts, "secret");
        AccountViews.AccountSession account = accounts.create("Editable");

        AccountViews.AdminAccountUpdate updated = controller.updateAccount("secret", account.accountId(),
                new Requests.AdminUpdateAccount("Renamed", 7_777, "mmmm-nnnn-pppp"));
        assertThat(updated.account().nickname()).isEqualTo("Renamed");
        assertThat(updated.account().chips()).isEqualTo(7_777);
        assertThat(updated.loginCode()).isEqualTo("MMMM-NNNN-PPPP");
        assertThat(accounts.login("Renamed", "MMMMNNNNPPPP").accountId()).isEqualTo(account.accountId());

        AccountViews.AdminAccountUpdate untouched = controller.updateAccount(
                "secret", account.accountId(), null);
        assertThat(untouched.account().nickname()).isEqualTo("Renamed");
        assertThat(untouched.account().chips()).isEqualTo(7_777);
        assertThat(untouched.loginCode()).isNull();
    }

    @Test
    void setsEveryAccountToTheSameGoldTotalAndOnlyTouchesTheWalletOfSeatedPlayers() {
        Path file = temporaryDirectory.resolve("admin-all-chips.json");
        PokerSettings settings = new PokerSettings((Path) null);
        AccountService accounts = new AccountService(new ObjectMapper().findAndRegisterModules(), settings, file);
        TableService tables = new TableService(mock(SimpMessagingTemplate.class), settings, accounts);
        AdminController controller = new AdminController(tables, accounts, "secret");
        AccountViews.AccountSession alice = accounts.create("Alice");
        AccountViews.AccountSession bob = accounts.create("Bob");
        accounts.adminUpdate(alice.accountId(), null, 4_000, null);

        // Alice 4,000 金币，比赛带入 2,000：上桌 2,000、备用 0、钱包 2,000
        TableViews.SessionView aliceSeat = tables.create("周末牌局", "ignored",
                alice.accountId(), alice.accountToken(), 2, false, 0, 2_000);
        tables.join(aliceSeat.table().id(), "ignored", bob.accountId(), bob.accountToken(), 2_000);
        TableViews.SessionView guest = tables.create("游客桌", "Guest", 2, false, 0, 2_000);

        assertThat(controller.updateAllChips("secret", new Requests.AdminSetAllChips(9_000))
        ).extracting(AccountViews.AdminAccount::chips).containsOnly(9_000);

        // 比赛筹码原样不动，差额全进钱包
        TableViews.PlayerView aliceView = player(tables.get(
                aliceSeat.table().id(), aliceSeat.playerId(), aliceSeat.reconnectToken()), aliceSeat.playerId());
        assertThat(aliceView.chips()).isEqualTo(2_000);
        assertThat(aliceView.reserveChips()).isZero();
        assertThat(aliceView.totalChips()).isEqualTo(2_000);
        assertThat(aliceView.walletChips()).isEqualTo(7_000);
        assertThat(aliceView.goldChips()).isEqualTo(9_000);

        // 之后钱包追加 + 补码都只挪动位置，账号总金币不变
        tables.rebuy(aliceSeat.table().id(), aliceSeat.playerId(), aliceSeat.reconnectToken(), 1_000);
        tables.topUp(aliceSeat.table().id(), aliceSeat.playerId(), aliceSeat.reconnectToken(), 500);
        assertThat(accounts.adminList()).extracting(AccountViews.AdminAccount::chips).containsOnly(9_000);
        // 游客没账号，不会被一键改金币波及：比赛带入 2,000 之外还有 8,000 留在虚拟钱包
        TableViews.PlayerView guestView = player(tables.get(guest.table().id(), guest.playerId(), guest.reconnectToken()), guest.playerId());
        assertThat(guestView.totalChips()).isEqualTo(2_000);
        assertThat(guestView.goldChips()).isEqualTo(10_000);

        AccountService reloaded = new AccountService(new ObjectMapper().findAndRegisterModules(), settings, file);
        assertThat(reloaded.adminList()).extracting(AccountViews.AdminAccount::chips).containsOnly(9_000);
    }

    @Test
    void keepsTheLiveStackWhenResettingChipsDuringAHand() {
        PokerSettings settings = new PokerSettings((Path) null);
        AccountService accounts = new AccountService(new ObjectMapper().findAndRegisterModules(),
                settings, temporaryDirectory.resolve("admin-live-chips.json"));
        TableService tables = new TableService(mock(SimpMessagingTemplate.class), settings, accounts);
        AdminController controller = new AdminController(tables, accounts, "secret");
        AccountViews.AccountSession alice = accounts.create("Alice");
        AccountViews.AccountSession bob = accounts.create("Bob");
        TableViews.SessionView aliceSeat = tables.create("进行中", "ignored",
                alice.accountId(), alice.accountToken(), 2, false, 0, 2_000);
        tables.join(aliceSeat.table().id(), "ignored", bob.accountId(), bob.accountToken(), 2_000);
        tables.start(aliceSeat.table().id(), aliceSeat.playerId(), aliceSeat.reconnectToken());

        TableViews.PlayerView before = player(tables.get(
                aliceSeat.table().id(), aliceSeat.playerId(), aliceSeat.reconnectToken()), aliceSeat.playerId());
        controller.updateAllChips("secret", new Requests.AdminSetAllChips(7_000));
        TableViews.PlayerView after = player(tables.get(
                aliceSeat.table().id(), aliceSeat.playerId(), aliceSeat.reconnectToken()), aliceSeat.playerId());

        // 手牌进行中桌上筹码不动；比赛筹码也不动，钱包补足到 7,000
        assertThat(after.chips()).isEqualTo(before.chips());
        assertThat(after.reserveChips()).isEqualTo(before.reserveChips());
        // 牌局进行中视图不暴露钱包金额（只有账号资料里能看到）
        assertThat(after.walletChips()).isNull();
        assertThat(after.goldChips()).isNull();
        assertThat(accounts.profile(alice.accountId(), alice.accountToken()).chips()).isEqualTo(7_000);
    }

    private static TableViews.PlayerView player(TableViews.TableView table, java.util.UUID playerId) {
        return table.players().stream()
                .filter(player -> player.id().equals(playerId))
                .findFirst().orElseThrow();
    }
}
