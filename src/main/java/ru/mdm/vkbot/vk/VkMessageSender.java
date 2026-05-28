package ru.mdm.vkbot.vk;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import ru.mdm.vkbot.model.BotResponse;

import java.util.concurrent.ThreadLocalRandom;

@Component
public class VkMessageSender {

    private final RestClient vkApi;

    @Value("${vk.access-token}")
    private String token;

    @Value("${vk.api-version}")
    private String apiVersion;

    public VkMessageSender(RestClient vkApiRestClient) {
        this.vkApi = vkApiRestClient;
    }

    public void send(long peerId, BotResponse response) {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("access_token", token);
        params.add("v", apiVersion);
        params.add("peer_id", String.valueOf(peerId));
        params.add("random_id", String.valueOf(ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE)));
        params.add("message", response.text());

        if (response.keyboardJson() != null && !response.keyboardJson().isBlank()) {
            params.add("keyboard", response.keyboardJson());
        }

        JsonNode result = vkApi.post()
            .uri("/messages.send")
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .body(params)
            .retrieve()
            .body(JsonNode.class);

        if (result == null || result.has("error")) {
            throw new IllegalStateException("VK did not send message: " + result);
        }
    }
}
