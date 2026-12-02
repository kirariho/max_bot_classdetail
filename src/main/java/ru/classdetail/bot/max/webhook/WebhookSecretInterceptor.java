package ru.classdetail.bot.max.webhook;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import ru.classdetail.bot.max.config.MaxProperties;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Проверяет заголовок X-Max-Bot-Api-Secret на эндпоинте Webhook.
 *
 * Подпись сравнивается в постоянное время: обычное equals() по строке
 * позволяет по времени ответа подбирать секрет побайтно.
 * Фильтр применяется только к пути webhook, остальные запросы
 * (health-check балансировщика и т.п.) проходят без проверки.
 */
@Slf4j
@Component
public class WebhookSecretInterceptor implements HandlerInterceptor {

    public static final String SECRET_HEADER = "X-Max-Bot-Api-Secret";

    private final MaxProperties maxProperties;

    public WebhookSecretInterceptor(MaxProperties maxProperties) {
        this.maxProperties = maxProperties;
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler
    ) {
        String expectedSecret = resolveExpectedSecret();

        if (expectedSecret == null) {
            log.error(
                    "Webhook включён, но секрет не задан. Запрос отклонён."
            );
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            return false;
        }

        String receivedSecret = request.getHeader(SECRET_HEADER);

        if (!constantTimeEquals(expectedSecret, receivedSecret)) {
            log.warn(
                    "Webhook-запрос с неверным секретом отклонён. remoteAddress={}",
                    request.getRemoteAddr()
            );
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            return false;
        }

        return true;
    }

    private String resolveExpectedSecret() {
        MaxProperties.Webhook webhook = maxProperties.getWebhook();

        if (webhook != null
                && webhook.getSecret() != null
                && !webhook.getSecret().isBlank()) {
            return webhook.getSecret();
        }

        String fallback = maxProperties.getWebhookSecret();

        return fallback == null || fallback.isBlank() ? null : fallback;
    }

    private boolean constantTimeEquals(String expected, String received) {
        if (received == null) {
            return false;
        }

        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                received.getBytes(StandardCharsets.UTF_8)
        );
    }
}
