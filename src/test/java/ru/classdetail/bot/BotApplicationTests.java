package ru.classdetail.bot;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Полный подъём контекста требует доступных PostgreSQL (с применёнными
 * Liquibase-миграциями), RabbitMQ и действующего токена MAX, поэтому
 * в обычном прогоне тестов он отключён.
 * Проверка миграций выполняется отдельно — на чистой базе.
 */
@Disabled("Требует запущенных PostgreSQL, RabbitMQ и действующего токена MAX")
@SpringBootTest
class BotApplicationTests {

    @Test
    void contextLoads() {
    }

}
