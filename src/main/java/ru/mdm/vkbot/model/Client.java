package ru.mdm.vkbot.model;

public record Client(long id, long vkUserId, String firstName, String lastName, String phone) {

    public String displayName() {
        String fullName = ((firstName == null ? "" : firstName) + " " + (lastName == null ? "" : lastName)).trim();
        return fullName.isBlank() ? "Клиент VK " + vkUserId : fullName;
    }
}
