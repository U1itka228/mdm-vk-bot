package ru.mdm.vkbot;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import ru.mdm.vkbot.bot.BotService;
import ru.mdm.vkbot.model.BotResponse;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
    "vk.enabled=false",
    "spring.datasource.url=jdbc:sqlite:./target/test-mdm.db"
})
class BotServiceIntegrationTest {

    private static final long CLIENT_VK_ID = 100200300L;
    private static final long MANAGER_VK_ID = 556335238L;

    @Autowired
    private BotService botService;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void resetDatabase() {
        jdbc.update("delete from messages");
        jdbc.update("delete from status_history");
        jdbc.update("delete from requests");
        jdbc.update("delete from clients");
        jdbc.update("delete from vk_bot_sessions");
        jdbc.update("delete from admin_audit_log");
        jdbc.update("delete from products where id > 6");
        jdbc.update("delete from categories where id > 4");
        jdbc.update("update managers set vk_user_id = ?, active = 1 where id = 1", MANAGER_VK_ID);
    }

    @Test
    void clientCanCreateRequestAndSeeItInHistory() {
        BotResponse menu = botService.handle(CLIENT_VK_ID, "начать", "Иван", "Петров");
        assertThat(menu.text()).contains("МДМ");
        assertThat(menu.keyboardJson()).contains("Посмотреть каталог", "Оформить заявку");

        BotResponse categories = botService.handle(CLIENT_VK_ID, "Оформить заявку", "Иван", "Петров");
        assertThat(categories.text()).contains("Оформление заявки", "Категории продукции");

        BotResponse products = botService.handle(CLIENT_VK_ID, "1", "Иван", "Петров");
        assertThat(products.text()).contains("Вы выбрали направление", "Ассортимент");

        BotResponse descriptionStep = botService.handle(CLIENT_VK_ID, "1", "Иван", "Петров");
        assertThat(descriptionStep.text()).contains("Опишите задачу");

        BotResponse phoneStep = botService.handle(CLIENT_VK_ID, "Нужен расчет кухни по размерам", "Иван", "Петров");
        assertThat(phoneStep.text()).contains("Оставьте номер телефона");

        BotResponse invalidPhone = botService.handle(CLIENT_VK_ID, "123", "Иван", "Петров");
        assertThat(invalidPhone.text()).contains("слишком короткий");

        BotResponse draft = botService.handle(CLIENT_VK_ID, "+7 900 000-00-00", "Иван", "Петров");
        assertThat(draft.text()).contains("Проверьте заявку", "Нужен расчет кухни по размерам");

        BotResponse created = botService.handle(CLIENT_VK_ID, "Подтвердить заявку", "Иван", "Петров");
        assertThat(created.text()).contains("Заявка принята", "Номер: MDM-", "Новая");

        Integer requestCount = jdbc.queryForObject("select count(*) from requests", Integer.class);
        assertThat(requestCount).isEqualTo(1);

        BotResponse history = botService.handle(CLIENT_VK_ID, "Мои заявки", "Иван", "Петров");
        assertThat(history.text()).contains("Ваши последние заявки", "Новая");
    }

    @Test
    void managerCanChangeRequestStatusAndClientReceivesNotification() {
        createClientRequest();

        Long requestId = jdbc.queryForObject("select id from requests order by id desc limit 1", Long.class);
        String requestNumber = jdbc.queryForObject("select request_number from requests where id = ?", String.class, requestId);

        BotResponse denied = botService.handle(777888999L, "админ", null, null);
        assertThat(denied.text()).doesNotContain("Административный режим");

        BotResponse adminMenu = botService.handle(MANAGER_VK_ID, "админ", "Менеджер", "МДМ");
        assertThat(adminMenu.text()).contains("Административный режим");

        BotResponse idStep = botService.handle(MANAGER_VK_ID, "Изменить статус", "Менеджер", "МДМ");
        assertThat(idStep.text()).contains("Введите ID заявки");

        BotResponse statusStep = botService.handle(MANAGER_VK_ID, String.valueOf(requestId), "Менеджер", "МДМ");
        assertThat(statusStep.text()).contains("Выберите новый статус заявки");
        assertThat(statusStep.keyboardJson()).contains("В работе");

        BotResponse changed = botService.handle(MANAGER_VK_ID, "В работе", "Менеджер", "МДМ");
        assertThat(changed.text()).contains("Статус заявки обновлен", "Клиенту отправлено уведомление");
        assertThat(changed.notifications()).hasSize(1);
        assertThat(changed.notifications().get(0).peerId()).isEqualTo(CLIENT_VK_ID);
        assertThat(changed.notifications().get(0).text()).contains(requestNumber, "В работе");

        String status = jdbc.queryForObject("select status from requests where id = ?", String.class, requestId);
        assertThat(status).isEqualTo("IN_PROGRESS");

        Integer historyCount = jdbc.queryForObject(
            "select count(*) from status_history where request_id = ? and new_status = 'IN_PROGRESS'",
            Integer.class,
            requestId
        );
        assertThat(historyCount).isEqualTo(1);

        Integer auditCount = jdbc.queryForObject(
            "select count(*) from admin_audit_log where action = 'CHANGE_STATUS'",
            Integer.class
        );
        assertThat(auditCount).isEqualTo(1);
    }

    private void createClientRequest() {
        botService.handle(CLIENT_VK_ID, "начать", "Иван", "Петров");
        botService.handle(CLIENT_VK_ID, "Оформить заявку", "Иван", "Петров");
        botService.handle(CLIENT_VK_ID, "1", "Иван", "Петров");
        botService.handle(CLIENT_VK_ID, "1", "Иван", "Петров");
        botService.handle(CLIENT_VK_ID, "Нужен расчет кухни по размерам", "Иван", "Петров");
        botService.handle(CLIENT_VK_ID, "+7 900 000-00-00", "Иван", "Петров");
        botService.handle(CLIENT_VK_ID, "Подтвердить заявку", "Иван", "Петров");
    }
}
