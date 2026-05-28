package ru.mdm.vkbot.model;

import java.util.List;

public record BotResponse(String text, String keyboardJson, List<OutgoingMessage> notifications) {

    public static BotResponse text(String text) {
        return new BotResponse(text, null, List.of());
    }

    public static BotResponse keyboard(String text, String keyboardJson) {
        return new BotResponse(text, keyboardJson, List.of());
    }

    public BotResponse withNotification(long peerId, String text) {
        return new BotResponse(this.text, this.keyboardJson, List.of(new OutgoingMessage(peerId, text)));
    }
}
