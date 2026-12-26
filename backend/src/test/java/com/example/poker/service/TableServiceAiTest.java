package com.example.poker.service;

import com.example.poker.domain.ActionType;
import com.example.poker.domain.AiProfile;
import com.example.poker.domain.GamePhase;
import com.example.poker.domain.Tournament;
import com.example.poker.dto.TableViews;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class TableServiceAiTest {
    private TableViews.TableView advanceToHuman(TableService service, TableViews.SessionView session) {
        var id = session.table().id();
        for (int i = 0; i < 100; i++) {
            var view = service.get(id, session.playerId(), session.reconnectToken());
            if (view.players().stream().noneMatch(p -> p.ai() && p.currentTurn())) return view;
            service.expireTurns(Instant.ofEpochMilli(view.actionDeadline()));
        }
        throw new AssertionError("AI 未交还行动权");
    }

    @Test
    void waitsThenPublishesOneDecisionPerTick() {
        var service = new TableService(mock(SimpMessagingTemplate.class));
        var session = service.create("节奏", "Alice", 4, true, 3);
        var id = session.table().id();
        var start = service.start(id, session.playerId(), session.reconnectToken());
        var actor = start.players().stream().filter(TableViews.PlayerView::currentTurn).findFirst().orElseThrow();
        assertThat(actor.ai()).isTrue();
        service.expireTurns(Instant.ofEpochMilli(start.actionDeadline() - start.actionTimeSeconds() * 1000L));
        assertThat(service.get(id, session.playerId(), session.reconnectToken()).version()).isEqualTo(start.version());
        service.expireTurns(Instant.ofEpochMilli(start.actionDeadline()));
        var next = service.get(id, session.playerId(), session.reconnectToken());
        assertThat(next.version()).isEqualTo(start.version() + 1);
        assertThat(next.lastAiAction().playerId()).isEqualTo(actor.id());
        assertThat(next.lastAiAction().label()).isNotBlank();
        assertThat(next.players()).filteredOn(TableViews.PlayerView::currentTurn)
                .singleElement().satisfies(p -> assertThat(p.ai()).isFalse());
        assertThat(next.players()).filteredOn(TableViews.PlayerView::ai)
                .allSatisfy(p -> assertThat(p.cards()).containsOnly("??"));
    }

    @Test
    void privateTablePlaysToCompletionAgainstAi() {
        TableService service = new TableService(mock(SimpMessagingTemplate.class));
        TableViews.SessionView session = service.create("单人训练", "Alice", 2, true, 1);
        TableViews.TableView table = session.table();

        assertThat(service.list()).isEmpty();
        assertThat(service.adminList()).singleElement().satisfies(summary -> {
            assertThat(summary.privateTable()).isTrue();
            assertThat(summary.aiCount()).isEqualTo(1);
        });
        assertThat(table.players()).anyMatch(TableViews.PlayerView::ai);

        table = service.start(table.id(), session.playerId(), session.reconnectToken());
        for (int actions = 0; actions < 100 && !"SHOWDOWN".equals(table.phase().name()); actions++) {
            table = advanceToHuman(service, session);
            if (table.phase().name().equals("SHOWDOWN")) break;
            TableViews.PlayerView human = table.players().stream()
                    .filter(player -> player.id().equals(session.playerId())).findFirst().orElseThrow();
            assertThat(human.currentTurn()).isTrue();
            int callAmount = Math.max(0, table.currentBet() - human.streetBet());
            ActionType action = callAmount == 0 ? ActionType.CHECK
                    : callAmount >= human.chips() ? ActionType.ALL_IN : ActionType.CALL;
            table = service.act(table.id(), session.playerId(), session.reconnectToken(), action, null);
        }

        assertThat(table.phase().name()).isEqualTo("SHOWDOWN");
        assertThat(table.players().stream().mapToInt(TableViews.PlayerView::chips).sum()).isEqualTo(4_000);
    }

    @Test
    void multipleAiPlayersCompleteSeveralHandsWithoutInvalidActions() {
        TableService service = new TableService(mock(SimpMessagingTemplate.class));
        TableViews.SessionView session = service.create("多人 AI 压力测试", "Alice", 4, true, 3);
        TableViews.TableView table = session.table();

        for (int hand = 0; hand < 3; hand++) {
            table = service.start(table.id(), session.playerId(), session.reconnectToken());
            for (int actions = 0; actions < 20 && !"SHOWDOWN".equals(table.phase().name()); actions++) {
                table = advanceToHuman(service, session);
                if (table.phase().name().equals("SHOWDOWN")) break;
                TableViews.PlayerView human = table.players().stream()
                        .filter(player -> player.id().equals(session.playerId())).findFirst().orElseThrow();
                assertThat(human.currentTurn()).isTrue();
                table = service.act(table.id(), session.playerId(), session.reconnectToken(),
                        ActionType.FOLD, null);
            }
            assertThat(table.phase().name()).isEqualTo("SHOWDOWN");
        }
    }

    @Test
    void strategyAdviceIsAvailableOnlyForPrivateTables() {
        TableService service = new TableService(mock(SimpMessagingTemplate.class));
        TableViews.SessionView privateSession = service.create("私人训练", "Alice", 2, true, 1);
        TableViews.SessionView publicSession = service.create("公开桌", "Bob", 2, false, 0);

        assertThat(service.advice(privateSession.table().id(), privateSession.playerId(),
                privateSession.reconnectToken()).available()).isFalse();
        assertThatThrownBy(() -> service.advice(publicSession.table().id(), publicSession.playerId(),
                publicSession.reconnectToken())).hasMessageContaining("仅支持私人 AI 牌桌");
    }

    @Test
    void nineSeatTurboPlaysToCompletionUsingRealAiTurns() {
        var service = new TableService(mock(SimpMessagingTemplate.class));
        var session = service.create("极速赛", "Alice", null, null, 9, true, null, null,
                false, null, null, new AiProfile(AiProfile.Level.EASY, AiProfile.Style.MIXED),
                true, Tournament.Format.TURBO);
        var view = session.table();
        assertThat(view.players()).hasSize(9);
        assertThat(view.players()).filteredOn(TableViews.PlayerView::ai).hasSize(8);
        for (int hand = 0; hand < 150 && view.tournament().champion() == null; hand++) {
            service.start(view.id(), session.playerId(), session.reconnectToken());
            view = advanceToHuman(service, session);
            if (view.phase() != GamePhase.SHOWDOWN) {
                assertThat(view.players()).filteredOn(TableViews.PlayerView::ai)
                        .allSatisfy(p -> assertThat(p.cards()).allMatch("??"::equals));
                service.act(view.id(), session.playerId(), session.reconnectToken(), ActionType.FOLD, null);
                view = advanceToHuman(service, session);
            }
            assertThat(view.phase()).isEqualTo(GamePhase.SHOWDOWN);
            assertThat(view.lastHand().handNumber()).isEqualTo(hand + 1);
            assertThat(view.players().stream().mapToInt(TableViews.PlayerView::chips).sum()).isEqualTo(27000);
        }
        assertThat(view.tournament().places()).hasSize(9).containsEntry(view.tournament().champion(), 1);
    }
}
