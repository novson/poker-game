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
        assertThatThrownBy(() -> controller.updateAccount("wrong", session.accountId(), null))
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
                new Requests.AdminUpdateAccount("Renamed", "mmmm-nnnn-pppp", null));
        assertThat(updated.account().nickname()).isEqualTo("Renamed");
        assertThat(updated.account().chips()).isEqualTo(account.profile().chips());
        assertThat(updated.loginCode()).isEqualTo("MMMM-NNNN-PPPP");
        assertThat(accounts.login("Renamed", "MMMMNNNNPPPP").accountId()).isEqualTo(account.accountId());

        AccountViews.AdminAccountUpdate untouched = controller.updateAccount(
                "secret", account.accountId(), null);
        assertThat(untouched.account().nickname()).isEqualTo("Renamed");
        assertThat(untouched.account().chips()).isEqualTo(account.profile().chips());
        assertThat(untouched.loginCode()).isNull();
    }

    @Test
    void rejectsLegacyChipEditsEvenWithAValidNickname() {
        ObjectMapper mapper = new ObjectMapper()
                .disable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        assertThatThrownBy(() -> mapper.readValue(
                "{\"nickname\":\"New\",\"chips\":9000}", Requests.AdminUpdateAccount.class))
                .isInstanceOf(com.fasterxml.jackson.databind.JsonMappingException.class);
    }

    @Test
    void sharedMappedNamesOnlyExposeTheInitialAndCanBeClearedIndependently() {
        var mapper = new ObjectMapper().findAndRegisterModules();
        var settings = new PokerSettings((Path) null);
        var file = temporaryDirectory.resolve("mapped.json");
        var accounts = new AccountService(mapper, settings, file);
        var alice = accounts.create("Alice");
        var bob = accounts.create("Bob");
        for (var account : java.util.List.of(alice, bob))
            accounts.adminUpdate(account.accountId(), null, null, " 小明 ");
        accounts.adminUpdate(alice.accountId(), "Ann", null, null);

        var restored = new AccountService(mapper, settings, file);
        var tables = new TableService(mock(SimpMessagingTemplate.class), settings, restored);
        var host = tables.create("Friends", "Ann", alice.accountId(), alice.accountToken(), 2, false, 0, 2000);
        var joined = tables.join(host.table().id(), "Bob", bob.accountId(), bob.accountToken(), 2000);
        assertThat(joined.table().players()).extracting(TableViews.PlayerView::avatarInitial)
                .containsExactly("小", "小");
        assertThat(joined.table().players()).extracting(TableViews.PlayerView::nickname)
                .containsExactlyInAnyOrder("Ann", "Bob");
        restored.adminUpdate(alice.accountId(), null, null, "");
        assertThat(restored.avatarInitial(alice.accountId())).isNull();
        assertThat(restored.avatarInitial(bob.accountId())).isEqualTo("小");
    }
}
