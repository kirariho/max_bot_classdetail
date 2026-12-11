package ru.classdetail.bot;

import org.junit.jupiter.api.Test;
import ru.classdetail.bot.client.model.MessageCreatedUpdate;
import ru.classdetail.bot.client.model.Update;
import ru.classdetail.bot.config.JacksonConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Проверяет, что конфигурация Jackson разбирает входящий payload MAX. */
class MaxWebhookJsonMappingTest {

    @Test
    void deserializesMessageSenderAndMenuText() throws Exception {
        String payload = """
                {"update_type":"message_created","timestamp":1796095999000,
                 "message":{"sender":{"user_id":178885387,"name":"Тест"},
                            "recipient":{"chat_id":338853492},
                            "timestamp":1796095999000,
                            "body":{"mid":"mid-test-1","seq":1,
                                    "text":"ЗАПРОС БОЛЕЕ ОДНОГО АРТИКУЛА"}}}
                """;

        Update update = new JacksonConfig().objectMapper().readValue(payload, Update.class);
        MessageCreatedUpdate created = assertInstanceOf(MessageCreatedUpdate.class, update);

        assertNotNull(created.getMessage());
        assertNotNull(created.getMessage().getSender());
        assertEquals(178885387L, created.getMessage().getSender().getUserId());
        assertEquals(338853492L, created.getMessage().getRecipient().getChatId());
        assertEquals("ЗАПРОС БОЛЕЕ ОДНОГО АРТИКУЛА", created.getMessage().getBody().getText());
    }
}
