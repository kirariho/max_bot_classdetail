package ru.classdetail.bot.load;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Нагрузочный прогонщик без внешних библиотек (Gatling/JMeter).
 *
 * Идея: N виртуальных пользователей одновременно стартуют по общему
 * сигналу (CountDownLatch), каждый выполняет сценарий repeats раз.
 * Такой запуск позволяет отделить собственно деградацию приложения
 * от разброса по времени старта потоков.
 *
 * Результат — сводка: сколько операций завершилось ошибкой, какие
 * именно исключения и насколько выросло время ответа относительно
 * первого шага.
 */
public final class LoadRunner {

    private LoadRunner() {
    }

    /**
     * Единица работы одного виртуального пользователя.
     * Индексы передаются, чтобы сценарий мог выбрать уникальные данные
     * (например, maxUserId) и не упираться в конфликт уникальных ключей.
     */
    @FunctionalInterface
    public interface Scenario {
        void run(int userIndex, int iteration) throws Exception;
    }

    public static LoadResult run(int users, int repeats, Scenario scenario) {
        ExecutorService pool = Executors.newFixedThreadPool(users);
        CountDownLatch startSignal = new CountDownLatch(1);
        CountDownLatch doneSignal = new CountDownLatch(users);

        AtomicInteger successes = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();
        List<String> errors = Collections.synchronizedList(new ArrayList<>());
        List<Long> durationsMs = Collections.synchronizedList(new ArrayList<>());

        for (int user = 0; user < users; user++) {
            final int userIndex = user;

            pool.submit(() -> {
                try {
                    startSignal.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }

                try {
                    for (int iteration = 0; iteration < repeats; iteration++) {
                        long startedAt = System.nanoTime();

                        try {
                            scenario.run(userIndex, iteration);
                            successes.incrementAndGet();
                        } catch (Exception e) {
                            failures.incrementAndGet();
                            errors.add(describe(e));
                        } finally {
                            durationsMs.add(
                                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
                            );
                        }
                    }
                } finally {
                    doneSignal.countDown();
                }
            });
        }

        long totalStartedAt = System.nanoTime();
        startSignal.countDown();

        try {
            boolean finished = doneSignal.await(
                    LoadTestProperties.MAX_RUN_TIMEOUT.toMillis(),
                    TimeUnit.MILLISECONDS
            );

            if (!finished) {
                throw new IllegalStateException(
                        "Нагрузочный прогон не завершился за "
                                + LoadTestProperties.MAX_RUN_TIMEOUT
                );
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Нагрузочный прогон прерван.", e);
        } finally {
            pool.shutdownNow();
        }

        Duration elapsed = Duration.ofNanos(System.nanoTime() - totalStartedAt);

        return new LoadResult(
                users,
                repeats,
                successes.get(),
                failures.get(),
                List.copyOf(errors),
                List.copyOf(durationsMs),
                elapsed
        );
    }

    private static String describe(Throwable error) {
        Throwable root = error;

        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }

        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }
}
