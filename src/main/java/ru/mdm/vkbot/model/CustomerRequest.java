package ru.mdm.vkbot.model;

public record CustomerRequest(
    long id,
    String number,
    long clientId,
    long clientVkUserId,
    String clientName,
    String status,
    String description,
    String phone,
    String createdAt
) {
}
