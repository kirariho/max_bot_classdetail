package ru.classdetail.bot.load;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Вывод результата нагрузочного прогона в лог теста.
 * Отдельный класс, чтобы тесты, не поднимающие контекст Spring,
 * тоже могли печатать сводку.
 */
public final class LoadProbeLog {

    private static final Logger log = LoggerFactory.getLogger(LoadProbeLog.class);

    private LoadProbeLog() {
    }

    public static void log(String scenario, LoadResult result) {
        log.error("LOAD RESULT [{}] {}", scenario, result.summary());

        if (result.failures() > 0) {
            log.error("LOAD ERRORS [{}]\n{}", scenario, result.errorBreakdown());
        }
    }
}
