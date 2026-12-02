package ru.classdetail.bot.load;

import java.time.Duration;
import java.util.List;
import java.util.LongSummaryStatistics;

/**
 * Результат нагрузочного прогона: успехи, ошибки и распределение
 * времени ответа. Именно эти числа, а не факт «тест зелёный»,
 * показывают, держит ли приложение нагрузку.
 */
public record LoadResult(
        int users,
        int repeats,
        int successes,
        int failures,
        List<String> errors,
        List<Long> durationsMs,
        Duration elapsed
) {

    public int totalOperations() {
        return successes + failures;
    }

    public double errorRatePercent() {
        if (totalOperations() == 0) {
            return 0.0;
        }

        return failures * 100.0 / totalOperations();
    }

    public double throughputPerSecond() {
        double seconds = elapsed.toMillis() / 1000.0;

        return seconds == 0.0 ? totalOperations() : totalOperations() / seconds;
    }

    public long averageMs() {
        return Math.round(statistics().getAverage());
    }

    public long minMs() {
        return statistics().getMin();
    }

    public long maxMs() {
        return statistics().getMax();
    }

    /**
     * Перцентиль по времени ответа. p95 и p99 важнее среднего:
     * именно хвост распределения ощущают пользователи.
     */
    public long percentileMs(double percentile) {
        if (durationsMs.isEmpty()) {
            return 0L;
        }

        List<Long> sorted = durationsMs.stream().sorted().toList();
        int index = (int) Math.ceil(percentile / 100.0 * sorted.size()) - 1;
        int bounded = Math.max(0, Math.min(index, sorted.size() - 1));

        return sorted.get(bounded);
    }

    public String summary() {
        return String.format(
                "users=%d, operations=%d, ok=%d, failed=%d (%.2f%%), "
                        + "throughput=%.1f ops/s, avg=%d ms, p95=%d ms, p99=%d ms, max=%d ms, wall=%d ms",
                users,
                totalOperations(),
                successes,
                failures,
                errorRatePercent(),
                throughputPerSecond(),
                averageMs(),
                percentileMs(95),
                percentileMs(99),
                maxMs(),
                elapsed.toMillis()
        );
    }

    public String errorBreakdown() {
        if (errors.isEmpty()) {
            return "<нет ошибок>";
        }

        return errors.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        e -> e,
                        java.util.stream.Collectors.counting()))
                .entrySet()
                .stream()
                .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                .map(e -> e.getValue() + " x " + e.getKey())
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private LongSummaryStatistics statistics() {
        return durationsMs.stream()
                .mapToLong(Long::longValue)
                .summaryStatistics();
    }
}
