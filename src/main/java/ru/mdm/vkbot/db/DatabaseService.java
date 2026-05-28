package ru.mdm.vkbot.db;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import ru.mdm.vkbot.bot.BotState;
import ru.mdm.vkbot.model.BotSession;
import ru.mdm.vkbot.model.Category;
import ru.mdm.vkbot.model.Client;
import ru.mdm.vkbot.model.CustomerRequest;
import ru.mdm.vkbot.model.Manager;
import ru.mdm.vkbot.model.Product;
import ru.mdm.vkbot.model.RequestStatus;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class DatabaseService {

    private static final TypeReference<Map<String, String>> CONTEXT_TYPE = new TypeReference<>() {
    };
    private static final DateTimeFormatter NUMBER_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private static final String REQUEST_SELECT = """
        select r.*,
               c.vk_user_id as client_vk_user_id,
               trim(coalesce(c.first_name, '') || ' ' || coalesce(c.last_name, '')) as client_name
        from requests r
        join clients c on c.id = r.client_id
        """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    private final RowMapper<Client> clientMapper = (rs, rowNum) -> new Client(
        rs.getLong("id"),
        rs.getLong("vk_user_id"),
        rs.getString("first_name"),
        rs.getString("last_name"),
        rs.getString("phone")
    );

    private final RowMapper<Manager> managerMapper = (rs, rowNum) -> new Manager(
        rs.getLong("id"),
        rs.getLong("vk_user_id"),
        rs.getString("full_name"),
        rs.getString("role")
    );

    private final RowMapper<Category> categoryMapper = (rs, rowNum) -> new Category(
        rs.getLong("id"),
        rs.getString("name"),
        rs.getString("description")
    );

    private final RowMapper<Product> productMapper = (rs, rowNum) -> new Product(
        rs.getLong("id"),
        rs.getLong("category_id"),
        rs.getString("name"),
        rs.getString("price_note")
    );

    private final RowMapper<CustomerRequest> requestMapper = (rs, rowNum) -> new CustomerRequest(
        rs.getLong("id"),
        rs.getString("request_number"),
        rs.getLong("client_id"),
        rs.getLong("client_vk_user_id"),
        rs.getString("client_name"),
        rs.getString("status"),
        rs.getString("description"),
        rs.getString("phone"),
        rs.getString("created_at")
    );

    public DatabaseService(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public Client findOrCreateClient(long vkUserId, String firstName, String lastName) {
        Optional<Client> existing = findClient(vkUserId);
        if (existing.isPresent()) {
            updateClientName(vkUserId, firstName, lastName);
            return findClient(vkUserId).orElseThrow();
        }

        return findClient(vkUserId).orElseGet(() -> {
            jdbc.update(
                "insert into clients (vk_user_id, first_name, last_name) values (?, ?, ?)",
                vkUserId,
                blankToNull(firstName),
                blankToNull(lastName)
            );
            return findClient(vkUserId).orElseThrow();
        });
    }

    public Optional<Manager> findActiveManager(long vkUserId) {
        try {
            return Optional.ofNullable(jdbc.queryForObject(
                "select * from managers where vk_user_id = ? and active = 1",
                managerMapper,
                vkUserId
            ));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    public List<Category> categories() {
        return jdbc.query("select * from categories where active = 1 order by id", categoryMapper);
    }

    public Optional<Category> category(long id) {
        try {
            return Optional.ofNullable(jdbc.queryForObject(
                "select * from categories where id = ? and active = 1",
                categoryMapper,
                id
            ));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    public List<Product> products(long categoryId) {
        return jdbc.query(
            "select * from products where category_id = ? and active = 1 order by id",
            productMapper,
            categoryId
        );
    }

    public Optional<Product> product(long id) {
        try {
            return Optional.ofNullable(jdbc.queryForObject(
                "select * from products where id = ? and active = 1",
                productMapper,
                id
            ));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    public BotSession session(long vkUserId) {
        try {
            return jdbc.queryForObject(
                "select * from vk_bot_sessions where vk_user_id = ?",
                (rs, rowNum) -> new BotSession(
                    rs.getLong("vk_user_id"),
                    BotState.valueOf(rs.getString("state")),
                    readContext(rs.getString("context_json"))
                ),
                vkUserId
            );
        } catch (EmptyResultDataAccessException exception) {
            BotSession session = new BotSession(vkUserId, BotState.MAIN_MENU, Map.of());
            saveSession(session);
            return session;
        }
    }

    public void saveSession(BotSession session) {
        jdbc.update(
            """
            insert into vk_bot_sessions (vk_user_id, state, context_json, updated_at)
            values (?, ?, ?, current_timestamp)
            on conflict(vk_user_id) do update set
                state = excluded.state,
                context_json = excluded.context_json,
                updated_at = current_timestamp
            """,
            session.vkUserId(),
            session.state().name(),
            writeContext(session.context())
        );
    }

    public void saveMessage(Long clientId, Long requestId, String direction, String text) {
        jdbc.update(
            "insert into messages (client_id, request_id, direction, message_text) values (?, ?, ?, ?)",
            clientId,
            requestId,
            direction,
            text
        );
    }

    public void updateClientPhone(long clientId, String phone) {
        jdbc.update("update clients set phone = ?, updated_at = current_timestamp where id = ?", phone, clientId);
    }

    private void updateClientName(long vkUserId, String firstName, String lastName) {
        if ((firstName == null || firstName.isBlank()) && (lastName == null || lastName.isBlank())) {
            return;
        }

        jdbc.update(
            """
            update clients
            set first_name = coalesce(first_name, ?),
                last_name = coalesce(last_name, ?),
                updated_at = current_timestamp
            where vk_user_id = ?
            """,
            blankToNull(firstName),
            blankToNull(lastName),
            vkUserId
        );
    }

    public CustomerRequest createRequest(
        long clientId,
        Long categoryId,
        Long productId,
        String description,
        String phone
    ) {
        String number = "MDM-" + LocalDateTime.now().format(NUMBER_FORMAT);
        jdbc.update(
            """
            insert into requests (request_number, client_id, category_id, product_id, description, phone, status)
            values (?, ?, ?, ?, ?, ?, 'NEW')
            """,
            number,
            clientId,
            categoryId,
            productId,
            description,
            phone
        );

        CustomerRequest request = requestByNumber(number);
        jdbc.update(
            "insert into status_history (request_id, old_status, new_status, comment) values (?, null, 'NEW', ?)",
            request.id(),
            "Заявка создана через VK-бот"
        );
        return request;
    }

    public List<CustomerRequest> clientRequests(long clientId) {
        return jdbc.query(
            REQUEST_SELECT + " where r.client_id = ? order by r.created_at desc limit 10",
            requestMapper,
            clientId
        );
    }

    public List<CustomerRequest> activeRequests() {
        return jdbc.query(
            REQUEST_SELECT + " where r.status not in ('DONE', 'CANCELLED') order by r.created_at desc limit 10",
            requestMapper
        );
    }

    public List<CustomerRequest> requestsByStatus(RequestStatus status) {
        return jdbc.query(
            REQUEST_SELECT + " where r.status = ? order by r.created_at desc limit 10",
            requestMapper,
            status.name()
        );
    }

    public CustomerRequest changeStatus(long requestId, RequestStatus status, long managerId) {
        CustomerRequest current = requestById(requestId);
        jdbc.update(
            """
            update requests
            set status = ?,
                manager_id = ?,
                updated_at = current_timestamp,
                closed_at = case when ? in ('DONE', 'CANCELLED') then current_timestamp else closed_at end
            where id = ?
            """,
            status.name(),
            managerId,
            status.name(),
            requestId
        );
        jdbc.update(
            """
            insert into status_history (request_id, old_status, new_status, changed_by_manager_id, comment)
            values (?, ?, ?, ?, ?)
            """,
            requestId,
            current.status(),
            status.name(),
            managerId,
            "Статус изменен менеджером через VK-бот"
        );
        return requestById(requestId);
    }

    public Category addCategory(String name) {
        String slug = "category-" + System.currentTimeMillis();
        jdbc.update(
            "insert into categories (name, slug, description, active) values (?, ?, ?, 1)",
            name,
            slug,
            "Добавлено через административный режим VK-бота"
        );
        return jdbc.queryForObject("select * from categories where slug = ?", categoryMapper, slug);
    }

    public Product addProduct(long categoryId, String name) {
        jdbc.update(
            """
            insert into products (category_id, name, product_type, description, price_note, active)
            values (?, ?, 'SERVICE', ?, 'Стоимость рассчитывается индивидуально', 1)
            """,
            categoryId,
            name,
            "Добавлено через административный режим VK-бота"
        );
        return jdbc.queryForObject("select * from products order by id desc limit 1", productMapper);
    }

    public void audit(long managerId, String action, String details) {
        jdbc.update(
            "insert into admin_audit_log (manager_id, action, details) values (?, ?, ?)",
            managerId,
            action,
            details
        );
    }

    public Map<String, Integer> requestStatistics() {
        return jdbc.query(
            "select status, count(*) as cnt from requests group by status order by status",
            rs -> {
                Map<String, Integer> result = new LinkedHashMap<>();
                while (rs.next()) {
                    result.put(rs.getString("status"), rs.getInt("cnt"));
                }
                return result;
            }
        );
    }

    public int totalRequests() {
        return jdbc.queryForObject("select count(*) from requests", Integer.class);
    }

    private Optional<Client> findClient(long vkUserId) {
        try {
            return Optional.ofNullable(jdbc.queryForObject(
                "select * from clients where vk_user_id = ?",
                clientMapper,
                vkUserId
            ));
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    private CustomerRequest requestByNumber(String number) {
        return jdbc.queryForObject(REQUEST_SELECT + " where r.request_number = ?", requestMapper, number);
    }

    private CustomerRequest requestById(long id) {
        return jdbc.queryForObject(REQUEST_SELECT + " where r.id = ?", requestMapper, id);
    }

    private Map<String, String> readContext(String json) {
        try {
            return mapper.readValue(json, CONTEXT_TYPE);
        } catch (Exception exception) {
            return Map.of();
        }
    }

    private String writeContext(Map<String, String> context) {
        try {
            return mapper.writeValueAsString(context);
        } catch (Exception exception) {
            return "{}";
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
