package ru.classdetail.bot.load;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import ru.classdetail.bot.model.data.DialogStep;
import ru.classdetail.bot.service.BotUserService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Нагрузка на регистрацию: параллельные запуски диалога
 * и последовательные шаги подтверждения телефона и регистрации.
 *
 * Регистрация выбрана как объект нагрузки первой, потому что
 * это точка входа для каждого пользователя и первое обращение к БД
 * с уникальным ограничением на max_user_id.
 *
 * Запуск:
 * <pre>
 * ./gradlew test --tests "*RegistrationLoadTest" -Dload.users=50 -Dload.repeats=20
 * </pre>
 */
@Tag("load")
@SpringBootTest
@ActiveProfiles("loadtest")
@Import(LoadTestDoubles.class)
@Sql(scripts = "classpath:loadtest/reset-bot-user.sql",
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class RegistrationLoadTest {

    private static final long BASE_USER_ID = 9_100_000_000L;

    @Autowired
    private BotUserService botUserService;

    @Autowired
    private LoadProbe probe;

    @Test
    @DisplayName("Регистрация: параллельный старт диалога новыми пользователями")
    void concurrentDialogStartForNewUsers() {
        LoadResult result = LoadRunner.run(
                LoadTestProperties.USERS,
                LoadTestProperties.REPEATS,
                (userIndex, iteration) -> {
                    long maxUserId = BASE_USER_ID + (long) userIndex * 100_000 + iteration;

                    botUserService.startDialog(
                            maxUserId,
                            maxUserId + 1,
                            "load-user-" + maxUserId
                    );
                }
        );

        probe.report("startDialog", result);
        LoadAssertions.assertHealthy("startDialog", result);

        assertTrue(result.successes() > 0, "должен быть хотя бы один успешный вызов");
    }

    @Test
    @DisplayName("Регистрация: повторный старт диалога одним и тем же пользователем")
    void repeatedDialogStartForSameUser() {
        long maxUserId = BASE_USER_ID + 777;

        LoadResult result = LoadRunner.run(
                LoadTestProperties.USERS,
                LoadTestProperties.REPEATS,
                (userIndex, iteration) -> botUserService.startDialog(
                        maxUserId,
                        maxUserId + 1,
                        "same-user"
                )
        );

        probe.report("startDialog-same-user", result);
        LoadAssertions.assertHealthy("startDialog-same-user", result);

        /*
         * Повторный старт не должен создавать второго пользователя:
         * это проверка отсутствия гонки на уникальном max_user_id.
         */
        int users = probe.countUsersWithId(maxUserId);
        assertEquals(1, users, "повторный старт не должен дублировать пользователя");
    }

    @Test
    @DisplayName("Регистрация: полный путь контакт -> код параллельно")
    void fullRegistrationFlowUnderLoad() {
        LoadResult result = LoadRunner.run(
                LoadTestProperties.USERS,
                LoadTestProperties.REPEATS,
                (userIndex, iteration) -> {
                    long maxUserId = BASE_USER_ID
                            + 10_000_000L
                            + (long) userIndex * 100_000
                            + iteration;

                    botUserService.startDialog(maxUserId, maxUserId + 1, "flow-user");

                    boolean contactAccepted = botUserService.acceptVerifiedContact(
                            maxUserId,
                            "+7999" + (maxUserId % 10_000_000L)
                    );

                    if (!contactAccepted) {
                        throw new IllegalStateException("контакт не принят");
                    }

                    boolean registered = botUserService.completeRegistration(
                            maxUserId,
                            "123456"
                    );

                    if (!registered) {
                        throw new IllegalStateException("регистрация не завершена");
                    }

                    botUserService.changeDialogStep(maxUserId, DialogStep.IDLE);
                }
        );

        probe.report("fullRegistration", result);
        LoadAssertions.assertHealthy("fullRegistration", result);
    }

    @Test
    @DisplayName("Регистрация: неверный код не переводит пользователя в REGISTERED")
    void invalidCodeDoesNotRegister() {
        long maxUserId = BASE_USER_ID + 888_001;
        botUserService.startDialog(maxUserId, maxUserId + 1, "bad-code");
        botUserService.acceptVerifiedContact(maxUserId, "+79990000001");

        // Код не из шести цифр — сервис обязан отказать.
        boolean registered = botUserService.completeRegistration(maxUserId, "12ab");

        assertEquals(false, registered);
    }
}
