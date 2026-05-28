package ru.mdm.vkbot.bot;

import org.springframework.stereotype.Service;
import ru.mdm.vkbot.db.DatabaseService;
import ru.mdm.vkbot.model.BotResponse;
import ru.mdm.vkbot.model.BotSession;
import ru.mdm.vkbot.model.Category;
import ru.mdm.vkbot.model.Client;
import ru.mdm.vkbot.model.CustomerRequest;
import ru.mdm.vkbot.model.Manager;
import ru.mdm.vkbot.model.Product;
import ru.mdm.vkbot.model.RequestStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class BotService {

    private final DatabaseService db;

    public BotService(DatabaseService db) {
        this.db = db;
    }

    public BotResponse handle(long vkUserId, String text, String firstName, String lastName) {
        String input = normalize(text);
        Client client = db.findOrCreateClient(vkUserId, firstName, lastName);
        Optional<Manager> manager = db.findActiveManager(vkUserId);
        BotSession session = db.session(vkUserId);

        db.saveMessage(client.id(), null, "INBOUND", text);

        BotResponse response;
        if (isStart(input)) {
            session.clear();
            session.state(BotState.MAIN_MENU);
            response = clientMenu();
        } else if (manager.isPresent() && isAdminMenuCommand(input)) {
            response = openAdminMenu(session);
        } else if (manager.isPresent() && isAdminState(session.state())) {
            response = handleAdminState(manager.get(), session, input);
        } else if (manager.isPresent() && isAdminCommand(input)) {
            response = handleAdminCommand(manager.get(), session, input);
        } else {
            response = handleClient(client, session, input, text);
        }

        db.saveSession(session);
        db.saveMessage(client.id(), null, "OUTBOUND", response.text());
        return response;
    }

    private BotResponse handleClient(Client client, BotSession session, String input, String text) {
        return switch (session.state()) {
            case CLIENT_CATEGORY -> chooseCategory(session, input);
            case CLIENT_PRODUCT -> chooseProduct(session, input);
            case CLIENT_DESCRIPTION -> enterDescription(session, text);
            case CLIENT_PHONE -> enterPhone(client, session, text);
            case CLIENT_CONFIRM -> confirmRequest(client, session, input);
            default -> handleClientCommand(client, session, input);
        };
    }

    private BotResponse handleClientCommand(Client client, BotSession session, String input) {
        if (isCatalogCommand(input)) {
            session.state(BotState.CLIENT_CATEGORY);
            return BotResponse.keyboard(formatCategories(session), categoriesKeyboard(session));
        }
        if (isRequestCommand(input)) {
            session.clear();
            session.state(BotState.CLIENT_CATEGORY);
            return BotResponse.keyboard("Оформление заявки\n\nСначала выберите направление:\n\n" + formatCategories(session), categoriesKeyboard(session));
        }
        if (isHistoryCommand(input)) {
            return BotResponse.keyboard(formatHistory(client), clientKeyboard());
        }
        if (isHelpCommand(input)) {
            return BotResponse.keyboard(helpText(), clientKeyboard());
        }
        return clientMenu();
    }

    private BotResponse chooseCategory(BotSession session, String input) {
        Long categoryId = resolveCategoryId(session, input);
        if (categoryId == null || db.category(categoryId).isEmpty()) {
            return BotResponse.keyboard(
                "Выберите категорию кнопкой или введите ее номер.\n\n" + formatCategories(session),
                categoriesKeyboard(session)
            );
        }

        Category category = db.category(categoryId).orElseThrow();
        session.put("category_id", String.valueOf(category.id()));
        session.state(BotState.CLIENT_PRODUCT);
        return BotResponse.keyboard(
            "Вы выбрали направление: " + category.name() + "\n\n" + formatProducts(session, category.id()),
            productsKeyboard(session, category.id())
        );
    }

    private BotResponse chooseProduct(BotSession session, String input) {
        if (input.equals("назад к категориям")) {
            session.state(BotState.CLIENT_CATEGORY);
            return BotResponse.keyboard(formatCategories(session), categoriesKeyboard(session));
        }

        if (input.equals("другое") || input.equals("другое / описать")) {
            session.put("product_id", "");
            session.state(BotState.CLIENT_DESCRIPTION);
            return BotResponse.text("Опишите задачу: изделие, размеры, материал, цвет, бюджет или пожелания.");
        }

        Long productId = resolveProductId(session, input);
        if (productId == null || db.product(productId).isEmpty()) {
            Long categoryId = parseLong(session.get("category_id"));
            return BotResponse.keyboard(
                "Выберите позицию кнопкой или напишите 'другое'.",
                categoryId == null ? clientKeyboard() : productsKeyboard(session, categoryId)
            );
        }

        Product product = db.product(productId).orElseThrow();
        session.put("product_id", String.valueOf(product.id()));
        session.state(BotState.CLIENT_DESCRIPTION);
        return BotResponse.text("Вы выбрали позицию: " + product.name() + "\n\nОпишите задачу: размеры, материал, цвет, бюджет или пожелания.");
    }

    private BotResponse enterDescription(BotSession session, String text) {
        if (text == null || text.isBlank()) {
            return BotResponse.text("Описание не должно быть пустым.");
        }

        session.put("description", text.trim());
        session.state(BotState.CLIENT_PHONE);
        return BotResponse.text("Оставьте номер телефона. Менеджер свяжется с вами по этой заявке.");
    }

    private BotResponse enterPhone(Client client, BotSession session, String text) {
        String phone = text == null ? "" : text.trim();
        if (phone.length() < 6) {
            return BotResponse.text("Похоже, номер слишком короткий. Укажите телефон для связи.");
        }

        db.updateClientPhone(client.id(), phone);
        session.put("phone", phone);
        session.state(BotState.CLIENT_CONFIRM);
        return BotResponse.keyboard(formatDraft(session), confirmKeyboard());
    }

    private BotResponse confirmRequest(Client client, BotSession session, String input) {
        if (input.equals("отменить") || input.equals("отменить заявку")) {
            session.clear();
            session.state(BotState.MAIN_MENU);
            return BotResponse.keyboard("Оформление заявки отменено.", clientKeyboard());
        }

        if (!input.equals("отправить заявку") && !input.equals("подтвердить заявку")) {
            return BotResponse.keyboard("Нажмите 'Подтвердить заявку' или 'Отменить заявку'.", confirmKeyboard());
        }

        CustomerRequest request = db.createRequest(
            client.id(),
            parseLong(session.get("category_id")),
            parseLong(session.get("product_id")),
            session.get("description"),
            session.get("phone")
        );

        session.clear();
        session.state(BotState.MAIN_MENU);
        return BotResponse.keyboard(
            """
            Заявка принята

            Номер: %s
            Статус: %s

            Менеджер увидит обращение в административном режиме.
            """.formatted(request.number(), statusTitle(request.status())),
            clientKeyboard()
        );
    }

    private BotResponse handleAdminCommand(Manager manager, BotSession session, String input) {
        if (isNewRequestsCommand(input)) {
            return BotResponse.keyboard(formatActiveRequests(), adminKeyboard());
        }
        if (isStatisticsCommand(input)) {
            return BotResponse.keyboard(formatStatistics(), statisticsKeyboard());
        }
        if (isStatusFilterCommand(input)) {
            RequestStatus status = statusFromText(input);
            return BotResponse.keyboard(formatRequestsByStatus(status), statusFilterKeyboard());
        }
        if (isAdminCatalogCommand(input)) {
            return BotResponse.keyboard(formatCategories(), adminKeyboard());
        }
        if (isChangeStatusCommand(input)) {
            session.state(BotState.ADMIN_STATUS_REQUEST_ID);
            return BotResponse.text("Введите ID заявки, например: 12");
        }
        if (isAddCategoryCommand(input)) {
            session.state(BotState.ADMIN_CATEGORY_NAME);
            return BotResponse.text("Введите название новой категории.");
        }
        if (isAddProductCommand(input)) {
            session.state(BotState.ADMIN_PRODUCT_CATEGORY);
            return BotResponse.keyboard("Выберите категорию для нового товара.\n\n" + formatCategories(), categoriesKeyboard("Админ меню"));
        }
        if (input.equals("клиентское меню") || input.equals("в клиентское меню")) {
            session.clear();
            session.state(BotState.MAIN_MENU);
            return clientMenu();
        }
        return openAdminMenu(session);
    }

    private BotResponse handleAdminState(Manager manager, BotSession session, String input) {
        return switch (session.state()) {
            case ADMIN_STATUS_REQUEST_ID -> {
                Long requestId = parseLong(input);
                if (requestId == null) {
                    yield BotResponse.text("Введите числовой ID заявки.");
                }
                session.put("request_id", String.valueOf(requestId));
                session.state(BotState.ADMIN_STATUS_VALUE);
                yield BotResponse.keyboard(statusList(), statusChangeKeyboard());
            }
            case ADMIN_STATUS_VALUE -> changeStatus(manager, session, input);
            case ADMIN_CATEGORY_NAME -> addCategory(manager, session, input);
            case ADMIN_PRODUCT_CATEGORY -> chooseProductCategory(session, input);
            case ADMIN_PRODUCT_NAME -> addProduct(manager, session, input);
            default -> openAdminMenu(session);
        };
    }

    private BotResponse changeStatus(Manager manager, BotSession session, String input) {
        Long requestId = parseLong(session.get("request_id"));
        RequestStatus status = parseStatus(input);
        if (requestId == null || status == null) {
            return BotResponse.keyboard("Не удалось определить заявку или статус.\n\n" + statusList(), statusChangeKeyboard());
        }

        try {
            CustomerRequest request = db.changeStatus(requestId, status, manager.id());
            db.audit(manager.id(), "CHANGE_STATUS", "request_id=" + requestId + ", status=" + status.name());
            session.clear();
            session.state(BotState.ADMIN_MENU);
            return BotResponse.keyboard(
                """
                Статус заявки обновлен

                Заявка: #%d %s
                Профиль VK: vk.com/id%d
                Новый статус: %s

                Клиенту отправлено уведомление.
                """.formatted(request.id(), request.number(), request.clientVkUserId(), status.title()),
                adminKeyboard()
            ).withNotification(request.clientVkUserId(), statusNotification(request));
        } catch (Exception exception) {
            return BotResponse.text("Заявка #" + requestId + " не найдена. Проверьте ID.");
        }
    }

    private BotResponse addCategory(Manager manager, BotSession session, String input) {
        if (input.isBlank()) {
            return BotResponse.text("Название категории не должно быть пустым.");
        }

        Category category = db.addCategory(input);
        db.audit(manager.id(), "ADD_CATEGORY", category.name());
        session.clear();
        session.state(BotState.ADMIN_MENU);
        return BotResponse.keyboard("Категория добавлена: " + category.name(), adminKeyboard());
    }

    private BotResponse chooseProductCategory(BotSession session, String input) {
        Long categoryId = parseLong(input);
        if (categoryId == null || db.category(categoryId).isEmpty()) {
            return BotResponse.text("Категория не найдена.\n\n" + formatCategories());
        }

        session.put("category_id", String.valueOf(categoryId));
        session.state(BotState.ADMIN_PRODUCT_NAME);
        return BotResponse.text("Введите название нового товара или услуги.");
    }

    private BotResponse addProduct(Manager manager, BotSession session, String input) {
        Long categoryId = parseLong(session.get("category_id"));
        if (categoryId == null || input.isBlank()) {
            return BotResponse.text("Введите корректное название товара.");
        }

        Product product = db.addProduct(categoryId, input);
        db.audit(manager.id(), "ADD_PRODUCT", product.name());
        session.clear();
        session.state(BotState.ADMIN_MENU);
        return BotResponse.keyboard("Товар добавлен: " + product.name(), adminKeyboard());
    }

    private BotResponse openAdminMenu(BotSession session) {
        session.clear();
        session.state(BotState.ADMIN_MENU);
        return BotResponse.keyboard("Административный режим МДМ\n\nВыберите действие с заявками или каталогом.", adminKeyboard());
    }

    private BotResponse clientMenu() {
        return BotResponse.keyboard("МДМ\n\nЗдесь можно посмотреть каталог, оформить заявку и проверить историю обращений.", clientKeyboard());
    }

    private String formatCategories() {
        StringBuilder text = new StringBuilder("Категории продукции:\n");
        for (Category category : db.categories()) {
            text.append(category.id()).append(". ").append(category.name()).append(" — ").append(category.description()).append('\n');
        }
        return text.append("\nВведите ID категории.").toString();
    }

    private String formatCategories(BotSession session) {
        List<Category> categories = db.categories();
        clearMapping(session, "category_");

        StringBuilder text = new StringBuilder("Категории продукции:\n");
        for (int i = 0; i < categories.size(); i++) {
            int displayNumber = i + 1;
            Category category = categories.get(i);
            session.put("category_" + displayNumber, String.valueOf(category.id()));
            text.append(displayNumber).append(". ").append(category.name()).append(" — ").append(category.description()).append('\n');
        }
        return text.append("\nВыберите категорию кнопкой ниже.").toString();
    }

    private String formatProducts(BotSession session, long categoryId) {
        List<Product> products = db.products(categoryId);
        clearMapping(session, "product_");
        if (products.isEmpty()) {
            return "В категории пока нет позиций. Напишите 'другое'.";
        }

        StringBuilder text = new StringBuilder("Ассортимент:\n");
        for (int i = 0; i < products.size(); i++) {
            int displayNumber = i + 1;
            Product product = products.get(i);
            session.put("product_" + displayNumber, String.valueOf(product.id()));
            text.append(displayNumber).append(". ").append(product.name()).append(" — ").append(product.priceNote()).append('\n');
        }
        return text.append("\nВыберите позицию кнопкой ниже или нажмите 'Другое / описать'.").toString();
    }

    private String formatDraft(BotSession session) {
        Long categoryId = parseLong(session.get("category_id"));
        Long productId = parseLong(session.get("product_id"));
        Category category = categoryId == null ? null : db.category(categoryId).orElse(null);
        Product product = productId == null ? null : db.product(productId).orElse(null);

        return """
            Проверьте заявку

            Категория: %s
            Позиция: %s
            Описание: %s
            Телефон: %s
            """.formatted(
            category == null ? "не указана" : category.name(),
            product == null ? "другое / уточнить" : product.name(),
            valueOrDash(session.get("description")),
            valueOrDash(session.get("phone"))
        );
    }

    private String formatHistory(Client client) {
        List<CustomerRequest> requests = db.clientRequests(client.id());
        if (requests.isEmpty()) {
            return "История обращений пока пустая.";
        }

        StringBuilder text = new StringBuilder("Ваши последние заявки\n\n");
        for (CustomerRequest request : requests) {
            text.append("Заявка #").append(request.id()).append('\n')
                .append("Номер: ").append(request.number()).append('\n')
                .append("Статус: ").append(statusTitle(request.status())).append('\n')
                .append("Дата: ").append(request.createdAt()).append("\n\n");
        }
        return text.toString();
    }

    private String formatActiveRequests() {
        List<CustomerRequest> requests = db.activeRequests();
        if (requests.isEmpty()) {
            return "Актуальных заявок нет.";
        }

        StringBuilder text = new StringBuilder("Актуальные заявки\n\n");
        for (CustomerRequest request : requests) {
            appendRequestCard(text, request);
        }
        return text.toString();
    }

    private String formatRequestsByStatus(RequestStatus status) {
        List<CustomerRequest> requests = db.requestsByStatus(status);
        if (requests.isEmpty()) {
            return "Заявок со статусом \"" + status.title() + "\" нет.";
        }

        StringBuilder text = new StringBuilder("Заявки: ").append(status.title()).append("\n\n");
        for (CustomerRequest request : requests) {
            appendRequestCard(text, request);
        }
        return text.toString();
    }

    private void appendRequestCard(StringBuilder text, CustomerRequest request) {
        text.append("Заявка #").append(request.id()).append('\n')
            .append("Номер: ").append(request.number()).append('\n')
            .append("Статус: ").append(statusTitle(request.status())).append('\n')
            .append("Профиль VK: vk.com/id").append(request.clientVkUserId()).append('\n')
            .append("Телефон: ").append(valueOrDash(request.phone())).append('\n')
            .append("Описание: ").append(cut(request.description(), 160)).append('\n')
            .append("------------------------------\n");
    }

    private String formatStatistics() {
        Map<String, Integer> stats = db.requestStatistics();
        StringBuilder text = new StringBuilder("Статистика заявок\n\nВсего: ").append(db.totalRequests()).append("\n\n");
        for (RequestStatus status : RequestStatus.values()) {
            text.append(status.title()).append(": ").append(stats.getOrDefault(status.name(), 0)).append('\n');
        }
        text.append("\nВыберите статус кнопкой ниже, чтобы открыть заявки этой категории.");
        return text.toString();
    }

    private String helpText() {
        return """
            Бот помогает оформить заявку в МДМ.
            Нажмите "Посмотреть каталог", чтобы изучить продукцию.
            Нажмите "Оформить заявку", чтобы оставить обращение менеджеру.
            Менеджер может ввести "админ", если его VK ID добавлен в список сотрудников.
            """;
    }

    private String statusList() {
        StringBuilder text = new StringBuilder("Выберите новый статус заявки\n\n");
        int index = 1;
        for (RequestStatus status : RequestStatus.values()) {
            text.append(index++).append(". ").append(status.title()).append(" (").append(status.name()).append(")").append('\n');
        }
        return text.toString();
    }

    private RequestStatus parseStatus(String input) {
        Long number = parseLong(input);
        if (number != null && number >= 1 && number <= RequestStatus.values().length) {
            return RequestStatus.values()[number.intValue() - 1];
        }

        RequestStatus status = statusFromText(input);
        if (status != null) {
            return status;
        }

        return null;
    }

    private RequestStatus statusFromText(String input) {
        try {
            return RequestStatus.valueOf(input.toUpperCase());
        } catch (IllegalArgumentException exception) {
            for (RequestStatus status : RequestStatus.values()) {
                if (normalize(status.title()).equals(input)) {
                    return status;
                }
            }
        }
        return null;
    }

    private boolean isStart(String input) {
        return input.equals("меню")
            || input.equals("главное меню")
            || input.equals("в меню")
            || input.equals("начать")
            || input.equals("/start");
    }

    private boolean isCatalogCommand(String input) {
        return input.equals("каталог")
            || input.equals("посмотреть каталог")
            || input.equals("выбрать продукцию");
    }

    private boolean isRequestCommand(String input) {
        return input.equals("оформить заявку")
            || input.equals("заявка")
            || input.equals("оставить заявку");
    }

    private boolean isHistoryCommand(String input) {
        return input.equals("история")
            || input.equals("мои заявки")
            || input.equals("история обращений");
    }

    private boolean isHelpCommand(String input) {
        return input.equals("помощь")
            || input.equals("как пользоваться");
    }

    private boolean isNewRequestsCommand(String input) {
        return input.equals("новые заявки")
            || input.equals("посмотреть заявки");
    }

    private boolean isStatisticsCommand(String input) {
        return input.equals("статистика")
            || input.equals("статистика заявок")
            || input.equals("назад к статистике");
    }

    private boolean isStatusFilterCommand(String input) {
        return statusFromText(input) != null;
    }

    private boolean isAdminCatalogCommand(String input) {
        return input.equals("категории")
            || input.equals("каталог")
            || input.equals("каталог товаров");
    }

    private boolean isChangeStatusCommand(String input) {
        return input.equals("сменить статус")
            || input.equals("изменить статус");
    }

    private boolean isAddCategoryCommand(String input) {
        return input.equals("добавить категорию")
            || input.equals("новая категория");
    }

    private boolean isAddProductCommand(String input) {
        return input.equals("добавить товар")
            || input.equals("новый товар");
    }

    private boolean isAdminMenuCommand(String input) {
        return input.equals("админ")
            || input.equals("админ меню");
    }

    private boolean isAdminCommand(String input) {
        return isNewRequestsCommand(input)
            || isChangeStatusCommand(input)
            || isStatisticsCommand(input)
            || isStatusFilterCommand(input)
            || isAdminCatalogCommand(input)
            || isAddCategoryCommand(input)
            || isAddProductCommand(input)
            || input.equals("клиентское меню")
            || input.equals("в клиентское меню");
    }

    private boolean isAdminState(BotState state) {
        return state == BotState.ADMIN_STATUS_REQUEST_ID
            || state == BotState.ADMIN_STATUS_VALUE
            || state == BotState.ADMIN_CATEGORY_NAME
            || state == BotState.ADMIN_PRODUCT_CATEGORY
            || state == BotState.ADMIN_PRODUCT_NAME;
    }

    private String clientKeyboard() {
        return keyboard(
            row(button("Посмотреть каталог", "primary"), button("Оформить заявку", "positive")),
            row(button("Мои заявки", "secondary"), button("Помощь", "secondary"))
        );
    }

    private String adminKeyboard() {
        return keyboard(
            row(button("Посмотреть заявки", "primary"), button("Изменить статус", "primary")),
            row(button("Статистика заявок", "secondary"), button("Каталог товаров", "secondary")),
            row(button("Добавить категорию", "secondary"), button("Добавить товар", "secondary")),
            row(button("В клиентское меню", "negative"))
        );
    }

    private String statisticsKeyboard() {
        List<String> buttons = new java.util.ArrayList<>();
        for (RequestStatus status : RequestStatus.values()) {
            buttons.add(button(status.title(), statusButtonColor(status)));
        }
        return keyboard(rows(buttons, button("Админ меню", "secondary")));
    }

    private String statusFilterKeyboard() {
        return keyboard(
            row(button("Назад к статистике", "primary")),
            row(button("Изменить статус", "secondary"), button("Админ меню", "secondary"))
        );
    }

    private String statusChangeKeyboard() {
        List<String> buttons = new java.util.ArrayList<>();
        for (RequestStatus status : RequestStatus.values()) {
            buttons.add(button(status.title(), statusButtonColor(status)));
        }
        return keyboard(rows(buttons, button("Админ меню", "secondary")));
    }

    private String statusButtonColor(RequestStatus status) {
        return switch (status) {
            case NEW, IN_PROGRESS, CALCULATION, IN_PRODUCTION -> "primary";
            case DONE, AGREED -> "positive";
            case CANCELLED -> "negative";
            default -> "secondary";
        };
    }

    private String confirmKeyboard() {
        return keyboard(row(button("Подтвердить заявку", "positive"), button("Отменить заявку", "negative")));
    }

    private String categoriesKeyboard() {
        return categoriesKeyboard("В меню");
    }

    private String categoriesKeyboard(String backLabel) {
        List<String> buttons = db.categories().stream()
            .map(category -> button(category.id() + ". " + category.name(), "primary"))
            .toList();
        return keyboard(rows(buttons, button(backLabel, "secondary")));
    }

    private String categoriesKeyboard(BotSession session) {
        return categoriesKeyboard(session, "В меню");
    }

    private String categoriesKeyboard(BotSession session, String backLabel) {
        List<Category> categories = db.categories();
        clearMapping(session, "category_");
        List<String> buttons = new java.util.ArrayList<>();
        for (int i = 0; i < categories.size(); i++) {
            int displayNumber = i + 1;
            Category category = categories.get(i);
            session.put("category_" + displayNumber, String.valueOf(category.id()));
            buttons.add(button(displayNumber + ". " + category.name(), "primary"));
        }
        return keyboard(rows(buttons, button(backLabel, "secondary")));
    }

    private String productsKeyboard(BotSession session, long categoryId) {
        List<Product> products = db.products(categoryId);
        clearMapping(session, "product_");
        List<String> buttons = new java.util.ArrayList<>();
        for (int i = 0; i < products.size(); i++) {
            int displayNumber = i + 1;
            Product product = products.get(i);
            session.put("product_" + displayNumber, String.valueOf(product.id()));
            buttons.add(button(displayNumber + ". " + product.name(), "primary"));
        }
        return keyboard(rows(buttons, button("Другое / описать", "secondary"), button("Назад к категориям", "secondary")));
    }

    private String keyboard(String... rows) {
        return "{\"one_time\":false,\"buttons\":[" + String.join(",", rows) + "]}";
    }

    private String keyboard(List<String> rows) {
        return "{\"one_time\":false,\"buttons\":[" + String.join(",", rows) + "]}";
    }

    private String row(String... buttons) {
        return "[" + String.join(",", buttons) + "]";
    }

    private String button(String label) {
        return button(label, "secondary");
    }

    private String button(String label, String color) {
        return "{\"action\":{\"type\":\"text\",\"label\":\"" + label + "\"},\"color\":\"" + color + "\"}";
    }

    private List<String> rows(List<String> buttons, String... extraButtons) {
        List<String> result = new java.util.ArrayList<>();
        for (int i = 0; i < buttons.size(); i += 2) {
            if (i + 1 < buttons.size()) {
                result.add(row(buttons.get(i), buttons.get(i + 1)));
            } else {
                result.add(row(buttons.get(i)));
            }
        }
        if (extraButtons.length > 0) {
            result.add(row(extraButtons));
        }
        return result;
    }

    private String normalize(String text) {
        return text == null ? "" : text.trim().toLowerCase();
    }

    private Long resolveCategoryId(BotSession session, String input) {
        Long displayNumber = parseLong(input);
        if (displayNumber == null) {
            return null;
        }

        String mappedId = session.get("category_" + displayNumber);
        return mappedId == null ? displayNumber : parseLong(mappedId);
    }

    private Long resolveProductId(BotSession session, String input) {
        Long displayNumber = parseLong(input);
        if (displayNumber == null) {
            return null;
        }

        String mappedId = session.get("product_" + displayNumber);
        return mappedId == null ? displayNumber : parseLong(mappedId);
    }

    private void clearMapping(BotSession session, String prefix) {
        session.context().keySet().removeIf(key -> key.startsWith(prefix));
    }

    private Long parseLong(String value) {
        try {
            if (value == null || value.isBlank()) {
                return null;
            }
            String trimmed = value.trim();
            StringBuilder number = new StringBuilder();
            for (int i = 0; i < trimmed.length(); i++) {
                char current = trimmed.charAt(i);
                if (!Character.isDigit(current)) {
                    break;
                }
                number.append(current);
            }
            return Long.parseLong(number.isEmpty() ? trimmed : number.toString());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private String statusTitle(String status) {
        try {
            return RequestStatus.valueOf(status).title();
        } catch (IllegalArgumentException exception) {
            return status;
        }
    }

    private String valueOrDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    private String statusNotification(CustomerRequest request) {
        return """
            Обновлен статус заявки

            Заявка: %s
            Новый статус: %s

            Если нужно уточнить детали, напишите сообщение в этот диалог.
            """.formatted(request.number(), statusTitle(request.status()));
    }

    private String cut(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return "-";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength - 3) + "...";
    }
}
