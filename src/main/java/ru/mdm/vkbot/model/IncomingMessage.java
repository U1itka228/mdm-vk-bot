package ru.mdm.vkbot.model;

public record IncomingMessage(long userId, long peerId, String text, String firstName, String lastName) {
}
