package ru.classdetail.bot.gatling;

import java.time.Duration;

/**
 * Параметры Gatling-симуляций.
 *
 * Значения читаются из системных свойств, чтобы один и тот же сценарий
 * можно было прогнать в разном профиле нагрузки без правки кода.
 */
public final class GatlingConfig {

    /** Базовый адрес приложения под нагрузкой. */
    public static final String BASE_URL = readString("gatling.base-url", "http://127.0.0.1:8080");

    /** Секрет webhook, который приложение ожидает в заголовке. */
    public static final String WEBHOOK_SECRET =
            readString("gatling.webhook-secret", "load-test-webhook-secret");

    /** Итоговое число виртуальных пользователей в сценарии. */
    public static final int USERS = readInt("gatling.users", 50);

    /** За сколько секунд «разогнать» нагрузку до целевого числа. */
    public static final int RAMP_SECONDS = readInt("gatling.ramp-seconds", 10);

    /** Длительность подачи нагрузки после выхода на плато. */
    public static final int DURATION_SECONDS = readInt("gatling.duration-seconds", 30);

    /** Сколько сообщений в секунду должен отправлять каждый пользователь. */
    public static final int MESSAGES_PER_SECOND = readInt("gatling.messages-per-second", 1);

    private GatlingConfig() {
    }

    private static String readString(String key, String defaultValue) {
        String value = System.getProperty(key);

        return value == null || value.isBlank() ? defaultValue : value.trim();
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

    /** Подсказка для оператора: как запускать симуляцию. */
    static void describe() {
        System.out.println(
                "[gatling] target=" + BASE_URL
                        + " users=" + USERS
                        + " ramp=" + RAMP_SECONDS + "s"
                        + " duration=" + DURATION_SECONDS + "s"
                        + " rps=" + MESSAGES_PER_SECOND
                        + " rampDuration=" + Duration.ofSeconds(RAMP_SECONDS)
        );
    }
}
