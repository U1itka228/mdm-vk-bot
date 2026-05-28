package ru.mdm.vkbot.model;

public enum RequestStatus {
    NEW("Новая"),
    IN_PROGRESS("В работе"),
    NEED_INFO("Нужно уточнение"),
    CALCULATION("Расчет"),
    AGREED("Согласована"),
    IN_PRODUCTION("В производстве"),
    DONE("Завершена"),
    CANCELLED("Отменена");

    private final String title;

    RequestStatus(String title) {
        this.title = title;
    }

    public String title() {
        return title;
    }
}
