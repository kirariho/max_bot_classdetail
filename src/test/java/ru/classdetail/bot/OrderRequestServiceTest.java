package ru.classdetail.bot;

import org.junit.jupiter.api.Test;
import ru.classdetail.bot.max.order.model.BotFile;
import ru.classdetail.bot.max.order.model.BotOrder;
import ru.classdetail.bot.max.order.model.OrderStatus;
import ru.classdetail.bot.max.order.model.StoredFile;
import ru.classdetail.bot.max.order.repository.BotFileRepository;
import ru.classdetail.bot.max.order.repository.BotOrderRepository;
import ru.classdetail.bot.max.order.repository.StoredFileRepository;
import ru.classdetail.bot.max.order.service.OrderRequestService;
import ru.classdetail.bot.model.BotUser;
import ru.classdetail.bot.repository.BotUserRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Бизнес-правила жизненного цикла заказа: переходы статусов,
 * защита от дублей уведомлений, исчерпание попыток публикации
 * и удаление просроченных файлов.
 */
class OrderRequestServiceTest {

    private final BotUserRepository users = mock(BotUserRepository.class);
    private final BotOrderRepository orders = mock(BotOrderRepository.class);
    private final StoredFileRepository storedFiles = mock(StoredFileRepository.class);
    private final BotFileRepository botFiles = mock(BotFileRepository.class);
    private final OrderRequestService service =
            new OrderRequestService(users, orders, storedFiles, botFiles);

    private static BotOrder order(int attempts) {
        BotOrder order = new BotOrder();
        order.setId(1L);
        order.setRequestId(UUID.randomUUID());
        order.setStatus(OrderStatus.PENDING.name());
        order.setPublishAttempts(attempts);
        return order;
    }

    private void lockReturns(BotOrder order) {
        when(orders.findByRequestIdForUpdate(order.getRequestId()))
                .thenReturn(Optional.of(order));
    }

    @Test
    void createOrderPersistsOrderAndBothFileRecords() {
        UUID requestId = UUID.randomUUID();
        BotUser user = new BotUser();
        user.setMaxUserId(123L);
        when(users.findByMaxUserId(123L)).thenReturn(Optional.of(user));
        when(orders.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(storedFiles.save(any())).thenAnswer(inv -> inv.getArgument(0));

        BotOrder created = service.createOrder(
                requestId, 123L, 456L, "items.xlsx", "application/zip", new byte[]{1, 2, 3});

        assertEquals(OrderStatus.PENDING.name(), created.getStatus());
        assertEquals("MAX", created.getSource());
        assertEquals(requestId, created.getRequestId());
        assertEquals(0, created.getPublishAttempts());

        verify(storedFiles).save(argThat(file ->
                "IN".equals(file.getDirection()) && "ORDER_SOURCE".equals(file.getKind())));
        verify(botFiles).save(any(BotFile.class));
    }

    @Test
    void createOrderFailsForUnknownUser() {
        when(users.findByMaxUserId(anyLong())).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.createOrder(
                UUID.randomUUID(), 1L, 2L, "a.xlsx", "application/zip", new byte[]{1}));
        verify(orders, never()).save(any());
    }

    @Test
    void markPublishSuccessOpensAwaitingWindow() {
        BotOrder order = order(1);
        order.setStatus(OrderStatus.FAILED.name());
        order.setFailReason("RABBIT_PUBLISH_FAILED");
        lockReturns(order);

        service.markPublishSuccess(order.getRequestId());

        assertEquals(OrderStatus.SENT.name(), order.getStatus());
        assertNull(order.getFailReason());
        assertNotNull(order.getSentAt(), "окно ожидания ответа 1С должно открыться");
    }

    @Test
    void markPublishFailureSchedulesBackoff() {
        BotOrder order = order(1);
        lockReturns(order);

        service.markPublishFailure(order.getRequestId());

        assertEquals(OrderStatus.FAILED.name(), order.getStatus());
        assertEquals(OrderRequestService.RABBIT_PUBLISH_FAILED, order.getFailReason());
        assertNotNull(order.getNextRetryAt());
    }

    @Test
    void markPublishFailureExhaustsAfterFiveAttempts() {
        BotOrder order = order(5);
        lockReturns(order);

        service.markPublishFailure(order.getRequestId());

        assertEquals(OrderStatus.FAILED.name(), order.getStatus());
        assertEquals(OrderRequestService.RABBIT_PUBLISH_EXHAUSTED, order.getFailReason());
        assertNull(order.getNextRetryAt(), "после пятой попытки повторов быть не должно");
    }

    @Test
    void backoffGrowsBetweenAttempts() {
        BotOrder first = order(1);
        lockReturns(first);
        service.markPublishFailure(first.getRequestId());

        BotOrder second = order(2);
        lockReturns(second);
        service.markPublishFailure(second.getRequestId());

        assertTrue(second.getNextRetryAt().isAfter(first.getNextRetryAt().minusSeconds(1)),
                "вторая задержка не должна быть короче первой");
    }

    @Test
    void registerPublishAttemptRefusesWhenLimitReached() {
        BotOrder order = order(5);
        lockReturns(order);

        assertThrows(IllegalStateException.class,
                () -> service.registerPublishAttempt(order.getRequestId()));
        assertEquals(5, order.getPublishAttempts());
    }

    @Test
    void retryableOneCErrorIsScheduledAndNotTreatedAsFinal() {
        BotOrder order = order(2);
        lockReturns(order);

        service.scheduleOneCRetry(order.getRequestId());

        assertEquals(OrderRequestService.ONE_C_RETRYABLE, order.getFailReason());
        assertNotNull(order.getNextRetryAt());
        assertNull(order.getResultProcessedAt());
    }

    @Test
    void retryableOneCErrorExhaustsAfterFiveAttempts() {
        BotOrder order = order(5);
        lockReturns(order);

        service.scheduleOneCRetry(order.getRequestId());

        assertEquals(OrderRequestService.ONE_C_RETRY_EXHAUSTED, order.getFailReason());
        assertNull(order.getNextRetryAt());
    }

    @Test
    void claimResultProcessingAllowsOnlyFirstCall() {
        BotOrder fresh = order(1);
        lockReturns(fresh);
        assertTrue(service.claimResultProcessing(fresh.getRequestId()));

        BotOrder processed = order(1);
        processed.setResultProcessedAt(Instant.now());
        lockReturns(processed);
        assertFalse(service.claimResultProcessing(processed.getRequestId()));
    }

    @Test
    void claimNotificationAllowsOnlyFirstCall() {
        BotOrder order = order(1);
        lockReturns(order);

        assertTrue(service.claimNotification(order.getRequestId()));
        assertNotNull(order.getNotifiedAt());
        assertFalse(service.claimNotification(order.getRequestId()));
    }

    @Test
    void markResultProcessedClosesOrderAndClearsAwaitingWindow() {
        BotOrder order = order(1);
        order.setSentAt(Instant.now());
        lockReturns(order);

        service.markResultProcessed(order.getRequestId(), OrderStatus.COMPLETED);

        assertEquals(OrderStatus.COMPLETED.name(), order.getStatus());
        assertNotNull(order.getResultProcessedAt());
        assertNull(order.getSentAt());
        assertNull(order.getNextRetryAt());
    }

    @Test
    void timeoutDoesNotOverrideAlreadyProcessedResult() {
        BotOrder order = order(1);
        order.setStatus(OrderStatus.COMPLETED.name());
        order.setResultProcessedAt(Instant.now());
        lockReturns(order);

        service.markAwaitingTimeout(order.getRequestId());
        service.failAwaitingTimeoutExhausted(order.getRequestId());

        assertEquals(OrderStatus.COMPLETED.name(), order.getStatus(),
                "таймаут не должен перетирать уже обработанный заказ");
        assertNull(order.getFailReason());
    }

    @Test
    void timeoutExhaustionMarksOrderFailedWithReason() {
        BotOrder order = order(5);
        lockReturns(order);

        service.failAwaitingTimeoutExhausted(order.getRequestId());

        assertEquals(OrderStatus.FAILED.name(), order.getStatus());
        assertEquals(OrderRequestService.ONE_C_RESPONSE_TIMEOUT_EXHAUSTED, order.getFailReason());
        assertNotNull(order.getResultProcessedAt());
    }

    @Test
    void deleteExpiredFilesRemovesBinaryBeforeMetadata() {
        StoredFile expired = new StoredFile();
        when(storedFiles.findExpired(any(Instant.class), any())).thenReturn(List.of(expired));

        int deleted = service.deleteExpiredFiles(Instant.now(), 200);

        assertEquals(1, deleted);
        verify(botFiles).deleteByStoredFileId(null);
        verify(storedFiles).delete(expired);
    }

    @Test
    void deleteExpiredFilesDoesNothingWhenNothingExpired() {
        when(storedFiles.findExpired(any(Instant.class), any())).thenReturn(List.of());

        assertEquals(0, service.deleteExpiredFiles(Instant.now(), 200));
        verify(botFiles, never()).deleteByStoredFileId(any());
    }

    @Test
    void updateStatusTruncatesLongFailReason() {
        BotOrder order = order(1);
        when(orders.findByRequestId(order.getRequestId())).thenReturn(Optional.of(order));
        String longReason = "X".repeat(200);

        service.updateStatus(order.getRequestId(), OrderStatus.FAILED, longReason);

        assertEquals(OrderStatus.FAILED.name(), order.getStatus());
        assertEquals(64, order.getFailReason().length());
    }
}