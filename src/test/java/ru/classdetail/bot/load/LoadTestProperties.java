package ru.classdetail.bot.load;

import java.time.Duration;

/**
 * Параметры нагрузочных тестов. Значения по умолчанию подобраны так,
 * чтобы прогон занимал единицы секунд и его можно было запускать
 * в обычном CI; для реальной оценки переопределяются свойствами JVM.
 */
public final class LoadTestProperties {

    /** Сколько виртуальных пользователей работают одновременно. */
    public static final int USERS = readInt("load.users", 20);

    /** Сколько операций выполняет каждый пользователь. */
    public static final int REPEATS = readInt("load.repeats", 10);

    /**
     * Предел длительности одного прогона. Если превышен, тест падает
     * с явной ошибкой, а не висит до таймаута Gradle.
     */
    public static final Duration MAX_RUN_TIMEOUT =
            Duration.ofSeconds(readInt("load.timeout-seconds", 180));

    /** Допустимая доля ошибок в процентах. */
    public static final double MAX_ERROR_RATE_PERCENT =
            Double.parseDouble(System.getProperty("load.max-error-rate", "0"));

    /**
     * Верхняя граница p95 в миллисекундах. Проверяется только при
     * явном включении, потому что порог зависит от машины и БД.
     */
    public static final long P95_BUDGET_MS =
            Long.parseLong(System.getProperty("load.p95-ms", "0"));

    private LoadTestProperties() {
    }

    private static int readInt(String key, int defaultValue) {
        String value = System.getProperty(key);

        if (value == null || value.isBlank()) {
            return defaultValue;
        }

        try {
            int parsed = Integer.parseInt(value.trim());
            return parsed > 0 ? parsed : defaultValue;
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
