package ru.mdm.vkbot.vk;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import ru.mdm.vkbot.model.IncomingMessage;

import java.util.ArrayList;
import java.util.List;

@Component
public class VkLongPollClient {

    private static final Logger log = LoggerFactory.getLogger(VkLongPollClient.class);

    private final RestClient vkApi;

    @Value("${vk.access-token}")
    private String token;

    @Value("${vk.api-version}")
    private String apiVersion;

    @Value("${vk.group-id}")
    private long groupId;

    @Value("${vk.long-poll.wait-seconds}")
    private int waitSeconds;

    private String server;
    private String key;
    private String ts;

    public VkLongPollClient(RestClient vkApiRestClient) {
        this.vkApi = vkApiRestClient;
    }

    public List<IncomingMessage> getNewMessages() {
        if (server == null || key == null || ts == null) {
            refreshServer();
        }

        String url = UriComponentsBuilder.fromHttpUrl(server)
            .queryParam("act", "a_check")
            .queryParam("key", key)
            .queryParam("ts", ts)
            .queryParam("wait", waitSeconds)
            .toUriString();

        JsonNode response = RestClient.create().get().uri(url).retrieve().body(JsonNode.class);
        if (response == null) {
            return List.of();
        }

        if (response.has("failed")) {
            log.warn("VK Long Poll session expired: {}", response);
            refreshServer();
            return List.of();
        }

        ts = response.path("ts").asText(ts);
        return parseMessages(response.path("updates"));
    }

    private void refreshServer() {
        JsonNode root = vkApi.get()
            .uri(uri -> uri.path("/groups.getLongPollServer")
                .queryParam("access_token", token)
                .queryParam("v", apiVersion)
                .queryParam("group_id", groupId)
                .build())
            .retrieve()
            .body(JsonNode.class);

        if (root == null || !root.has("response")) {
            throw new IllegalStateException("VK did not return Long Poll settings: " + root);
        }

        JsonNode response = root.path("response");
        server = response.path("server").asText();
        key = response.path("key").asText();
        ts = response.path("ts").asText();
        log.info("VK Long Poll server refreshed");
    }

    private List<IncomingMessage> parseMessages(JsonNode updates) {
        List<IncomingMessage> result = new ArrayList<>();
        for (JsonNode update : updates) {
            if (!"message_new".equals(update.path("type").asText())) {
                continue;
            }

            JsonNode message = update.path("object").path("message");
            JsonNode from = update.path("object").path("client_info").path("from");
            UserProfile profile = new UserProfile(
                from.path("first_name").asText(""),
                from.path("last_name").asText("")
            );
            if (profile.isBlank()) {
                profile = userProfile(message.path("from_id").asLong());
            }
            result.add(new IncomingMessage(
                message.path("from_id").asLong(),
                message.path("peer_id").asLong(),
                message.path("text").asText(""),
                profile.firstName(),
                profile.lastName()
            ));
        }
        return result;
    }

    private UserProfile userProfile(long userId) {
        if (userId <= 0) {
            return new UserProfile("", "");
        }

        try {
            JsonNode root = vkApi.get()
                .uri(uri -> uri.path("/users.get")
                    .queryParam("access_token", token)
                    .queryParam("v", apiVersion)
                    .queryParam("user_ids", userId)
                    .build())
                .retrieve()
                .body(JsonNode.class);

            JsonNode user = root == null ? null : root.path("response").path(0);
            if (user == null || user.isMissingNode()) {
                return new UserProfile("", "");
            }

            return new UserProfile(user.path("first_name").asText(""), user.path("last_name").asText(""));
        } catch (Exception exception) {
            log.warn("Could not load VK user profile for userId={}", userId, exception);
            return new UserProfile("", "");
        }
    }

    private record UserProfile(String firstName, String lastName) {
        private boolean isBlank() {
            return (firstName == null || firstName.isBlank()) && (lastName == null || lastName.isBlank());
        }
    }
}
