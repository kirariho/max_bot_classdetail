package ru.classdetail.bot.load;

/**
 * Проверки результатов нагрузочного прогона.
 *
 * Разделены на две группы: те, что обязаны выполняться всегда
 * (ошибок не должно быть вовсе), и те, что зависят от машины
 * и потому включаются явно через свойства.
 */
public final class LoadAssertions {

    private LoadAssertions() {
    }

    /**
     * Базовая проверка: прогон не должен терять операции.
     * Доля ошибок и p95 проверяются только если заданы пороги.
     */
    public static void assertHealthy(String scenario, LoadResult result) {
        if (result.totalOperations() == 0) {
            throw new AssertionError(
                    scenario + ": не выполнено ни одной операции. " + result.summary()
            );
        }

        if (result.errorRatePercent() > LoadTestProperties.MAX_ERROR_RATE_PERCENT) {
            throw new AssertionError(String.format(
                    "%s: доля ошибок %.2f%% превышает допустимые %.2f%%.%n%s%n%s",
                    scenario,
                    result.errorRatePercent(),
                    LoadTestProperties.MAX_ERROR_RATE_PERCENT,
                    result.summary(),
                    result.errorBreakdown()
            ));
        }

        if (LoadTestProperties.P95_BUDGET_MS > 0
                && result.percentileMs(95) > LoadTestProperties.P95_BUDGET_MS) {
            throw new AssertionError(String.format(
                    "%s: p95 = %d ms превышает бюджет %d ms.%n%s",
                    scenario,
                    result.percentileMs(95),
                    LoadTestProperties.P95_BUDGET_MS,
                    result.summary()
            ));
        }
    }
}
