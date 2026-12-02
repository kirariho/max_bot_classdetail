package ru.classdetail.bot;

import org.junit.jupiter.api.Test;
import ru.classdetail.bot.max.order.service.OrderRequestService;
import ru.classdetail.bot.max.service.scheduler.ExpiredFileCleanupScheduler;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Проверяет пакетную очистку просроченных файлов: цикл должен
 * останавливаться на неполной пачке и не выходить за лимит проходов,
 * иначе один запуск на хостинге может съесть всю память.
 */
class ExpiredFileCleanupSchedulerTest {

    @Test
    void stopsAfterPartialBatch() {
        OrderRequestService orders = mock(OrderRequestService.class);
        when(orders.deleteExpiredFiles(any(Instant.class), eq(200))).thenReturn(50, 999);

        ExpiredFileCleanupScheduler scheduler =
                new ExpiredFileCleanupScheduler(orders, 200, 25);

        scheduler.deleteExpiredFiles();

        verify(orders, times(1)).deleteExpiredFiles(any(Instant.class), eq(200));
    }

    @Test
    void keepsDrainingWhileBatchesAreFull() {
        OrderRequestService orders = mock(OrderRequestService.class);
        when(orders.deleteExpiredFiles(any(Instant.class), eq(10))).thenReturn(10, 10, 4);

        ExpiredFileCleanupScheduler scheduler =
                new ExpiredFileCleanupScheduler(orders, 10, 25);

        scheduler.deleteExpiredFiles();

        verify(orders, times(3)).deleteExpiredFiles(any(Instant.class), eq(10));
    }

    @Test
    void respectsMaxBatchesPerRun() {
        OrderRequestService orders = mock(OrderRequestService.class);
        when(orders.deleteExpiredFiles(any(Instant.class), eq(5))).thenReturn(5);

        ExpiredFileCleanupScheduler scheduler =
                new ExpiredFileCleanupScheduler(orders, 5, 3);

        scheduler.deleteExpiredFiles();

        verify(orders, times(3)).deleteExpiredFiles(any(Instant.class), eq(5));
    }

    @Test
    void doesNothingWhenNothingExpired() {
        OrderRequestService orders = mock(OrderRequestService.class);
        when(orders.deleteExpiredFiles(any(Instant.class), eq(200))).thenReturn(0);

        ExpiredFileCleanupScheduler scheduler =
                new ExpiredFileCleanupScheduler(orders, 200, 25);

        scheduler.deleteExpiredFiles();

        verify(orders, times(1)).deleteExpiredFiles(any(Instant.class), eq(200));
    }

    @Test
    void swallowsRepositoryFailureWithoutCrashingScheduler() {
        OrderRequestService orders = mock(OrderRequestService.class);
        when(orders.deleteExpiredFiles(any(Instant.class), eq(200)))
                .thenThrow(new IllegalStateException("БД недоступна"));

        ExpiredFileCleanupScheduler scheduler =
                new ExpiredFileCleanupScheduler(orders, 200, 25);

        // Планировщик обязан пережить ошибку и завершиться штатно.
        scheduler.deleteExpiredFiles();

        verify(orders, times(1)).deleteExpiredFiles(any(Instant.class), eq(200));
    }
}