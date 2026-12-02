package ru.classdetail.bot.load;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Нагрузка на входную точку Webhook: сколько событий MAX приложение
 * способно принять в единицу времени и остаётся ли ответ в рамках
 * лимита платформы (200 OK за 30 секунд).
 *
 * Проверяется именно приём: контроллер обязан ответить быстро,
 * а обработка уходит в отдельный пул потоков.
 */
@Tag("load")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "max.webhook.enabled=true",
                "max.webhook.secret=load-test-webhook-secret",
                "max.webhook.subscribe-on-startup=false",
                "max.webhook.unsubscribe-on-shutdown=false"
        }
)
@ActiveProfiles("loadtest")
@Import(LoadTestDoubles.class)
@Sql(scripts = "classpath:loadtest/reset-bot-user.sql",
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class WebhookIngressLoadTest {

    private static final String SECRET = "load-test-webhook-secret";

    @LocalServerPort
    private int port;

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    /**
     * Тело события bot_started: минимальный валидный Update,
     * который проходит десериализацию полиморфного Update.
     */
    private static String botStartedBody(long maxUserId, long chatId) {
        return """
                {
                  "update_type": "bot_started",
                  "timestamp": 1796095879565,
                  "chat_id": %d,
                  "user": {
                    "user_id": %d,
                    "name": "load-user",
                    "is_bot": false
                  }
                }
                """.formatted(chatId, maxUserId);
    }

    @Test
    @DisplayName("Webhook: параллельная доставка событий bot_started")
    void concurrentBotStartedDelivery() throws Exception {
        long baseUserId = 9_300_000_000L;

        LoadResult result = LoadRunner.run(
                LoadTestProperties.USERS,
                LoadTestProperties.REPEATS,
                (userIndex, iteration) -> {
                    long maxUserId = baseUserId + (long) userIndex * 100_000 + iteration;

                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create("http://127.0.0.1:" + port + "/max/webhook"))
                            .timeout(Duration.ofSeconds(25))
                            .header("Content-Type", "application/json")
                            .header("X-Max-Bot-Api-Secret", SECRET)
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    botStartedBody(maxUserId, maxUserId + 1)))
                            .build();

                    HttpResponse<String> response = HTTP_CLIENT.send(
                            request,
                            HttpResponse.BodyHandlers.ofString()
                    );

                    if (response.statusCode() != 200) {
                        throw new IllegalStateException(
                                "webhook вернул HTTP " + response.statusCode()
                        );
                    }
                }
        );

        LoadProbeLog.log("webhook-bot-started@" + port, result);
        LoadAssertions.assertHealthy("webhook-bot-started", result);
    }

    @Test
    @DisplayName("Webhook: запрос без секрета отклоняется под нагрузкой")
    void requestsWithoutSecretAreRejected() {
        LoadResult result = LoadRunner.run(
                LoadTestProperties.USERS,
                LoadTestProperties.REPEATS,
                (userIndex, iteration) -> {
                    long maxUserId = 9_400_000_000L + (long) userIndex * 100_000 + iteration;

                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create("http://127.0.0.1:" + port + "/max/webhook"))
                            .timeout(Duration.ofSeconds(15))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    botStartedBody(maxUserId, maxUserId + 1)))
                            .build();

                    HttpResponse<String> response = HTTP_CLIENT.send(
                            request,
                            HttpResponse.BodyHandlers.ofString()
                    );

                    if (response.statusCode() != 403) {
                        throw new IllegalStateException(
                                "ожидался HTTP 403, получен " + response.statusCode()
                        );
                    }
                }
        );

        // Здесь ошибок быть не должно: 403 — ожидаемый результат
        // для запроса без секрета.
        assertTrue(result.failures() == 0,
                "все запросы без секрета должны получать 403. " + result.summary());
        assertEquals(
                result.totalOperations(),
                result.successes(),
                "каждый запрос без секрета должен быть отклонён"
        );
    }
}
