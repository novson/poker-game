package com.example.poker.service;

import com.example.poker.dto.TableViews;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class TableServiceEmoteTest {
    @Test
    void validatesGiftRecipientsBeforeChargingCooldownAndDoesNotChangeTheHand() {
        var messaging = mock(SimpMessagingTemplate.class);
        var service = new TableService(messaging);
        var session = service.create("好友", "Alice", 3, false, 0);
        var id = session.table().id();
        var bob = service.join(id, "Bob");
        var other = service.create("其他", "Coco", 2, false, 0);
        var before = service.start(id, session.playerId(), session.reconnectToken());
        clearInvocations(messaging);
        for (var target : new java.util.UUID[]{null, session.playerId(), other.playerId()}) {
            assertThatThrownBy(() -> service.emote(id, session.playerId(), session.reconnectToken(),
                    "gift-egg", target)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> service.emote(id, session.playerId(), session.reconnectToken(),
                "face-cry", bob.playerId())).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(messaging);
        var event = service.emote(id, session.playerId(), session.reconnectToken(), "gift-egg", bob.playerId());
        assertThat(event.targetPlayerId()).isEqualTo(bob.playerId());
        verify(messaging).convertAndSend("/topic/tables/" + id, event);
        assertThatThrownBy(() -> service.emote(id, session.playerId(), session.reconnectToken(),
                "face-laugh")).hasMessageContaining("太快");
        var after = service.get(id, session.playerId(), session.reconnectToken());
        assertThat(after.version()).isEqualTo(before.version());
        assertThat(after.actionDeadline()).isEqualTo(before.actionDeadline());
        assertThat(after.players()).isEqualTo(before.players());
    }

    @Test
    void broadcastsOnlyPresetEmotesFromAuthenticatedPlayers() {
        SimpMessagingTemplate messaging = mock(SimpMessagingTemplate.class);
        TableService service = new TableService(messaging);
        TableViews.SessionView session = service.create("语音桌", "小明", 2, true, 1);
        clearInvocations(messaging);

        TableViews.TableEvent event = service.emote(session.table().id(), session.playerId(),
                session.reconnectToken(), "nice-hand");

        assertThat(event.type()).isEqualTo("EMOTE");
        assertThat(event.nickname()).isEqualTo("小明");
        assertThat(event.text()).isEqualTo("打得不错");
        verify(messaging).convertAndSend("/topic/tables/" + session.table().id(), event);

        clearInvocations(messaging);
        assertThatThrownBy(() -> service.emote(session.table().id(), session.playerId(),
                session.reconnectToken(), "custom-message"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("不支持的语音表情");
        verifyNoInteractions(messaging);
    }
}
