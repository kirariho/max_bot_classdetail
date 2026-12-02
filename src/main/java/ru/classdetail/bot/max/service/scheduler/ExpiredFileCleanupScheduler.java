package ru.classdetail.bot.max.service.scheduler;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ru.classdetail.bot.max.order.service.OrderRequestService;

import java.time.Instant;

/**
 * Удаляет просроченные файлы (исходные Excel и результаты обработки),
 * чтобы бинарные данные не накапливались в PostgreSQL бесконечно.
 *
 * Удаление идёт пачками: один запуск сносит не больше batchSize записей,
 * чтобы не держать длинную транзакцию и не переполнять память хостинга.
 * Если пачка полная — следующий проход запускается сразу, а не через интервал.
 */
@Slf4j
@Component
public class ExpiredFileCleanupScheduler {

    private static final int FULL_BATCH_PAUSE_MS = 2_000;

    private final OrderRequestService orderRequestService;
    private final int batchSize;
    private final int maxBatchesPerRun;

    public ExpiredFileCleanupScheduler(
            OrderRequestService orderRequestService,
            @Value("${bot.files.cleanup.batch-size:200}") int batchSize,
            @Value("${bot.files.cleanup.max-batches-per-run:25}")
            int maxBatchesPerRun) {
        this.orderRequestService = orderRequestService;
        this.batchSize = batchSize;
        this.maxBatchesPerRun = maxBatchesPerRun;
    }

    @Scheduled(
            fixedDelayString = "${bot.files.cleanup.interval-ms:3600000}",
            initialDelayString = "${bot.files.cleanup.initial-delay-ms:60000}"
    )
    public void deleteExpiredFiles() {
        int totalDeleted = 0;

        try {
            for (int batch = 0; batch < maxBatchesPerRun; batch++) {
                int deleted = orderRequestService.deleteExpiredFiles(
                        Instant.now(),
                        batchSize
                );

                totalDeleted += deleted;

                if (deleted < batchSize) {
                    break;
                }

                if (!pause()) {
                    break;
                }
            }
        } catch (RuntimeException e) {
            log.error(
                    "Ошибка при очистке просроченных файлов. Удалено за запуск: {}",
                    totalDeleted,
                    e
            );
            return;
        }

        if (totalDeleted > 0) {
            log.info(
                    "Очистка просроченных файлов завершена. Удалено записей: {}",
                    totalDeleted
            );
        }
    }

    private boolean pause() {
        try {
            Thread.sleep(FULL_BATCH_PAUSE_MS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.info("Очистка просроченных файлов прервана.");
            return false;
        }
    }
}
