package ru.classdetail.bot.max.webhook;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Подключает проверку секрета только к пути webhook.
 * Остальные эндпоинты (health-check, метрики) проходят без заголовка.
 */
@Configuration
@ConditionalOnProperty(
        prefix = "max.webhook",
        name = "enabled",
        havingValue = "true"
)
public class WebhookConfig implements WebMvcConfigurer {

    private final WebhookSecretInterceptor secretInterceptor;

    public WebhookConfig(WebhookSecretInterceptor secretInterceptor) {
        this.secretInterceptor = secretInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(secretInterceptor)
                .addPathPatterns("/max/webhook", "/max/webhook/**");
    }
}
