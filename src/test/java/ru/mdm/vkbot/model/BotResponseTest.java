package ru.mdm.vkbot.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BotResponseTest {

    @Test
    void withNotificationAddsClientNotificationWithoutChangingMainResponse() {
        BotResponse response = BotResponse
            .keyboard("Статус заявки обновлен", "{\"one_time\":false,\"buttons\":[]}")
            .withNotification(12345L, "Новый статус: В работе");

        assertThat(response.text()).isEqualTo("Статус заявки обновлен");
        assertThat(response.keyboardJson()).contains("buttons");
        assertThat(response.notifications()).hasSize(1);
        assertThat(response.notifications().get(0).peerId()).isEqualTo(12345L);
        assertThat(response.notifications().get(0).text()).contains("В работе");
    }
}
