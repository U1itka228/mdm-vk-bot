package ru.mdm.vkbot;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;
import ru.mdm.vkbot.bot.BotService;
import ru.mdm.vkbot.model.BotResponse;
import ru.mdm.vkbot.model.IncomingMessage;
import ru.mdm.vkbot.model.OutgoingMessage;
import ru.mdm.vkbot.vk.VkLongPollClient;
import ru.mdm.vkbot.vk.VkMessageSender;

@SpringBootApplication
public class MdmVkBotApplication {

    private static final Logger log = LoggerFactory.getLogger(MdmVkBotApplication.class);

    public static void main(String[] args) {
        SpringApplication.run(MdmVkBotApplication.class, args);
    }

    @Bean
    RestClient vkApiRestClient(@Value("${vk.api-url}") String apiUrl) {
        return RestClient.builder()
            .baseUrl(apiUrl)
            .build();
    }

    @Bean
    @ConditionalOnProperty(name = "vk.enabled", havingValue = "true")
    CommandLineRunner vkBotRunner(
        VkLongPollClient longPollClient,
        BotService botService,
        VkMessageSender messageSender
    ) {
        return args -> {
            log.info("MDM VK bot started");

            while (!Thread.currentThread().isInterrupted()) {
                try {
                    for (IncomingMessage message : longPollClient.getNewMessages()) {
                        log.info(
                            "Incoming VK message: userId={}, peerId={}, user={} {}, text={}",
                            message.userId(),
                            message.peerId(),
                            message.firstName(),
                            message.lastName(),
                            message.text()
                        );
                        BotResponse response = botService.handle(
                            message.userId(),
                            message.text(),
                            message.firstName(),
                            message.lastName()
                        );
                        messageSender.send(message.peerId(), response);
                        log.info("VK response sent to peerId={}", message.peerId());
                        for (OutgoingMessage notification : response.notifications()) {
                            messageSender.send(notification.peerId(), BotResponse.text(notification.text()));
                            log.info("VK notification sent to peerId={}", notification.peerId());
                        }
                    }
                } catch (Exception exception) {
                    log.error("VK Long Poll cycle failed", exception);
                    Thread.sleep(3000);
                }
            }
        };
    }
}
