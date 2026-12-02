package ru.classdetail.bot.gatling;

import io.gatling.javaapi.core.FeederBuilder;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.status;

/**
 * Нагрузка на приём событий MAX через Webhook.
 *
 * Проверяем ровно то, за что отвечает приложение: принять событие,
 * десериализовать его и подтвердить доставку ответом 200. Тяжёлая
 * обработка уходит в отдельный пул, поэтому здесь измеряется
 * пропускная способность входной точки.
 *
 * Запуск:
 * <pre>
 * ./gradlew gatlingRun -Dgatling.users=100 -Dgatling.ramp-seconds=20
 * </pre>
 *
 * Приложение должно быть поднято с включённым webhook:
 * <pre>
 * MAX_WEBHOOK_ENABLED=true MAX_WEBHOOK_SECRET=... ./gradlew bootRun
 * </pre>
 */
public class WebhookSimulation extends Simulation {

    private static final long BASE_USER_ID = 9_500_000_000L;

    /**
     * Фидер уникальных пользователей.
     *
     * Каждый запрос получает собственные maxUserId и chatId: иначе все
     * виртуальные пользователи писали бы одну строку и упирались
     * в блокировки, что исказило бы картину нагрузки.
     *
     * Фидер конечный, с циклическим повторением: так устроен API
     * Gatling 3.13 — бесконечного итератора там нет.
     */
    private static final FeederBuilder<Object> USER_FEEDER =
            listFeeder(buildUserData(10_000)).circular();

    private final HttpProtocolBuilder httpProtocol = http
            .baseUrl(GatlingConfig.BASE_URL)
            .acceptHeader("application/json")
            .contentTypeHeader("application/json");

    private final ScenarioBuilder botStarted = scenario("Webhook: bot_started")
            .feed(USER_FEEDER)
            .exec(
                    http("POST /max/webhook")
                            .post("/max/webhook")
                            .header("X-Max-Bot-Api-Secret", GatlingConfig.WEBHOOK_SECRET)
                            .body(StringBody(session -> botStartedBody(
                                    session.getLong("maxUserId"),
                                    session.getLong("chatId")
                            )))
                            .check(status().is(200))
            );

    {
        GatlingConfig.describe();

        setUp(
                botStarted.injectOpen(
                        rampUsers(GatlingConfig.USERS)
                                .during(Duration.ofSeconds(GatlingConfig.RAMP_SECONDS)),
                        constantUsersPerSec(GatlingConfig.MESSAGES_PER_SECOND)
                                .during(Duration.ofSeconds(GatlingConfig.DURATION_SECONDS))
                )
        ).protocols(httpProtocol)
                .assertions(
                        global().failedRequests().percent().lt(1.0)
                );
    }

    private static List<Map<String, Object>> buildUserData(int count) {
        List<Map<String, Object>> users = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            long maxUserId = BASE_USER_ID + i;

            Map<String, Object> row = new HashMap<>();
            row.put("maxUserId", maxUserId);
            row.put("chatId", maxUserId + 1);
            users.add(row);
        }

        return users;
    }

    private static String botStartedBody(long maxUserId, long chatId) {
        return """
                {
                  "update_type": "bot_started",
                  "timestamp": 1796095879565,
                  "chat_id": %d,
                  "user": {
                    "user_id": %d,
                    "name": "gatling-user",
                    "is_bot": false
                  }
                }
                """.formatted(chatId, maxUserId);
    }
}
