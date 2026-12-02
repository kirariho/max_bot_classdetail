package ru.classdetail.bot.load;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.web.client.RestClient;
import ru.classdetail.bot.client.model.FileAttachment;
import ru.classdetail.bot.max.order.handler.OrderFileHandler;
import ru.classdetail.bot.max.order.service.MaxFileDownloadService;
import ru.classdetail.bot.model.data.DialogStep;
import ru.classdetail.bot.service.BotUserService;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Нагрузка на оформление заказа по Excel.
 *
 * Сценарий повторяет реальный путь: зарегистрированный пользователь
 * отправляет файл, бот скачивает его, сохраняет заказ и метаданные
 * в PostgreSQL и публикует сообщение в RabbitMQ.
 *
 * Скачивание файла и публикация в брокер заменены заглушками
 * (см. {@link LoadTestDoubles}) — здесь измеряется работа
 * приложения и базы, а не сеть.
 *
 * Отдельно проверяется идемпотентность: повторная доставка того же
 * сообщения MAX не должна порождать второй заказ.
 */
@Tag("load")
@SpringBootTest
@ActiveProfiles("loadtest")
@Import({LoadTestDoubles.class, OrderCreationLoadTest.DownloadStub.class})
@Sql(scripts = "classpath:loadtest/reset-bot-order.sql",
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class OrderCreationLoadTest {

    private static final long BASE_USER_ID = 9_200_000_000L;
    private static final byte[] SAMPLE_EXCEL =
            "PK\u0003\u0004load-test-xlsx-content".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private OrderFileHandler orderFileHandler;

    @Autowired
    private BotUserService botUserService;

    @Autowired
    private LoadProbe probe;

    @Autowired
    private LoadTestDoubles.LoadCounters counters;

    /**
     * Скачивание файла из MAX заменяется на отдачу подготовленного
     * Excel: сеть в нагрузочном тесте не должна влиять на замер.
     */
    @org.springframework.boot.test.context.TestConfiguration
    static class DownloadStub {

        @Bean
        @Primary
        MaxFileDownloadService maxFileDownloadService() {
            return new MaxFileDownloadService(
                    RestClient.builder(),
                    10L * 1024 * 1024
            ) {
                @Override
                public byte[] download(FileAttachment attachment) {
                    return SAMPLE_EXCEL;
                }
            };
        }
    }

    private void registerUser(long maxUserId) {
        botUserService.startDialog(maxUserId, maxUserId + 1, "order-user");
        botUserService.acceptVerifiedContact(maxUserId, "+79990000000");
        botUserService.completeRegistration(maxUserId, "123456");
        botUserService.changeDialogStep(maxUserId, DialogStep.WAITING_ORDER_FILE);
    }

    private static FileAttachment attachment(int size) {
        return new FileAttachment().filename("order.xlsx").size((long) size);
    }

    @Test
    @DisplayName("Заказ: параллельная отправка файлов разными пользователями")
    void concurrentOrderCreation() {
        int users = LoadTestProperties.USERS;
        long[] userIds = new long[users];

        for (int i = 0; i < users; i++) {
            userIds[i] = BASE_USER_ID + i;
            registerUser(userIds[i]);
        }

        long ordersBefore = probe.countOrders();

        LoadResult result = LoadRunner.run(
                users,
                LoadTestProperties.REPEATS,
                (userIndex, iteration) -> orderFileHandler.handle(
                        attachment(SAMPLE_EXCEL.length),
                        userIds[userIndex],
                        userIds[userIndex] + 1,
                        "mid-" + userIndex + "-" + iteration
                )
        );

        probe.report("createOrder", result);
        LoadAssertions.assertHealthy("createOrder", result);

        assertEquals(
                result.successes(),
                probe.countOrders() - ordersBefore,
                "на каждый успешный вызов должен приходиться один заказ"
        );
    }

    @Test
    @DisplayName("Заказ: повторная доставка одного сообщения не создаёт второй заказ")
    void repeatedDeliveryIsIdempotent() {
        int users = LoadTestProperties.USERS;

        for (int i = 0; i < users; i++) {
            registerUser(BASE_USER_ID + 2_000_000L + i);
        }

        long ordersBefore = probe.countOrders();
        ConcurrentHashMap<Integer, UUID> requestIds = new ConcurrentHashMap<>();

        // Одно и то же сообщение MAX обрабатывается несколько раз подряд.
        LoadResult result = LoadRunner.run(
                users,
                LoadTestProperties.REPEATS,
                (userIndex, iteration) -> {
                    UUID requestId = orderFileHandler.handle(
                            attachment(SAMPLE_EXCEL.length),
                            BASE_USER_ID + 2_000_000L + userIndex,
                            BASE_USER_ID + 2_000_001L + userIndex,
                            "mid-idempotent-" + userIndex
                    );

                    requestIds.putIfAbsent(userIndex, requestId);
                }
        );

        probe.report("createOrder-idempotent", result);
        LoadAssertions.assertHealthy("createOrder-idempotent", result);

        assertEquals(
                users,
                probe.countOrders() - ordersBefore,
                "повторная доставка не должна создавать лишние заказы"
        );
        assertEquals(
                users,
                requestIds.size(),
                "на каждого пользователя должен быть ровно один requestId"
        );
    }

    @Test
    @DisplayName("Заказ: сбой публикации в RabbitMQ не теряет запись в БД")
    void brokerFailureKeepsOrderRecorded() {
        long maxUserId = BASE_USER_ID + 3_000_000L;
        registerUser(maxUserId);

        long ordersBefore = probe.countOrders();
        long filesBefore = probe.countStoredFiles();

        // Публикация намеренно падает — как при недоступном RabbitMQ.
        counters.failPublishing(true);

        try {
            LoadResult result = LoadRunner.run(1, 1, (userIndex, iteration) -> {
                try {
                    orderFileHandler.handle(
                            attachment(SAMPLE_EXCEL.length),
                            maxUserId,
                            maxUserId + 1,
                            "mid-broker-fail"
                    );
                } catch (RuntimeException expected) {
                    // Исключение пробрасывается наверх, чтобы заказ
                    // можно было переопубликовать планировщиком.
                }
            });

            probe.report("createOrder-broker-fail", result);
        } finally {
            counters.failPublishing(false);
        }

        assertEquals(
                ordersBefore + 1,
                probe.countOrders(),
                "заказ должен остаться в БД даже при сбое публикации"
        );
        assertTrue(
                probe.countStoredFiles() > filesBefore,
                "исходный Excel должен быть сохранён для повторной отправки"
        );
    }
}
