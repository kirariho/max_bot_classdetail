package ru.classdetail.bot.max.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
//import org.springframework.context.annotation.Configuration;

@Getter
@Setter
//@Configuration
@ConfigurationProperties(prefix = "max")
public class MaxProperties {
    private String url;
    private String token;
    private String id;
    private String webhookSecret;

    /**
     * Настройки доставки событий через Webhook.
     */
    private Webhook webhook = new Webhook();

    @Getter
    @Setter
    public static class Webhook {
        /**
         * Включает приём событий через Webhook вместо Long Polling.
         * Режимы взаимоисключающие: MAX не поддерживает оба одновременно.
         */
        private boolean enabled = false;

        /**
         * Публичный HTTPS-адрес эндпоинта, например https://bot.example.com/max/webhook.
         * MAX требует HTTPS на порту 443.
         */
        private String url;

        /**
         * Секрет подписки. Приходит в заголовке X-Max-Bot-Api-Secret.
         */
        private String secret;

        /**
         * Регистрировать подписку в MAX при старте приложения.
         */
        private boolean subscribeOnStartup = true;

        /**
         * Снимать подписку при остановке приложения, чтобы вернуться
         * к Long Polling без ручных действий.
         */
        private boolean unsubscribeOnShutdown = false;
    }
}
