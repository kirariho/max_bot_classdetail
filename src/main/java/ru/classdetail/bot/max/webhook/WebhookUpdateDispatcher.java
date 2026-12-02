package ru.classdetail.bot.max.webhook;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Выполняет обработку webhook-обновлений вне потока Tomcat,
 * чтобы уложиться в 30-секундный лимит ответа MAX.
 *
 * Пул ограничен: при переполнении задача отклоняется, и контроллер
 * отвечает 5xx. Это осознанный выбор — лучше заставить MAX повторить
 * доставку, чем накопить необработанные события в памяти.
 */
@Slf4j
@Component
public class WebhookUpdateDispatcher {

    private final ExecutorService executor;

    public WebhookUpdateDispatcher(
            @Value("${max.webhook.workers:8}") int workers) {

        ThreadFactory threadFactory = new ThreadFactory() {
            private final AtomicInteger counter = new AtomicInteger();

            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(
                        runnable,
                        "max-webhook-" + counter.incrementAndGet()
                );
                thread.setDaemon(true);
                return thread;
            }
        };

        this.executor = new ThreadPoolExecutor(
                workers,
                workers,
                60L,
                TimeUnit.SECONDS,
                new SynchronousQueue<>(),
                threadFactory,
                new RejectedExecutionHandler() {
                    @Override
                    public void rejectedExecution(
                            Runnable runnable,
                            ThreadPoolExecutor pool) {
                        throw new RejectedExecutionException(
                                "Очередь webhook-обновлений переполнена."
                        );
                    }
                }
        );

        log.info(
                "Пул обработки webhook запущен. workers={}",
                workers
        );
    }

    /**
     * @return true, если задача принята к выполнению
     */
    public boolean dispatch(Runnable task) {
        try {
            executor.execute(task);
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();

        try {
            if (!executor.awaitTermination(20, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
