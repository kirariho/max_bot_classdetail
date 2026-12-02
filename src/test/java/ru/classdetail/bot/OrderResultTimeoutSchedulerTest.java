package ru.classdetail.bot;

import org.junit.jupiter.api.Test;
import ru.classdetail.bot.max.order.data.OrderFilePayload;
import ru.classdetail.bot.max.order.data.OrderMessageRequest;
import ru.classdetail.bot.max.order.model.BotOrder;
import ru.classdetail.bot.max.order.service.OrderRequestService;
import ru.classdetail.bot.max.product.OrderMessageProducer;
import ru.classdetail.bot.max.service.scheduler.OrderResultTimeoutScheduler;
import ru.classdetail.bot.max.service.sender.MessageSender;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Проверяет реакцию на молчание 1С: заказ должен быть переотправлен
 * с тем же requestId, а при исчерпании попыток — закрыт с уведомлением.
 */
class OrderResultTimeoutSchedulerTest {

    private static final long TIMEOUT_SECONDS = 600;

    private final OrderRequestService orders = mock(OrderRequestService.class);
    private final OrderMessageProducer producer = mock(OrderMessageProducer.class);
    private final MessageSender sender = mock(MessageSender.class);
    private final OrderResultTimeoutScheduler scheduler =
            new OrderResultTimeoutScheduler(orders, producer, sender, TIMEOUT_SECONDS, 20);

    private static BotOrder order(int publishAttempts) {
        BotOrder order = new BotOrder();
        order.setRequestId(UUID.randomUUID());
        order.setChatId(456L);
        order.setPublishAttempts(publishAttempts);
        order.setSentAt(Instant.now().minusSeconds(TIMEOUT_SECONDS + 60));
        return order;
    }

    private void noOtherBuckets() {
        when(orders.findAwaitingTimeoutOrders(anyInt())).thenReturn(List.of());
        when(orders.findAbandonedAwaitingOrders(anyInt())).thenReturn(List.of());
    }

    @Test
    void republishesOrderThatExceededTimeout() {
        BotOrder order = order(1);
        when(orders.findOrdersAwaitingResult(any(Instant.class), eq(20)))
                .thenReturn(List.of(order));
        noOtherBuckets();

        OrderMessageRequest request = new OrderMessageRequest(
                order.getRequestId(), 111L, 456L, "items.xlsx", "application/zip", 3L);
        when(orders.loadSourcePayload(order))
                .thenReturn(new OrderFilePayload(request, new byte[]{1, 2, 3}));

        scheduler.checkAwaitingOrders();

        verify(orders).markAwaitingTimeout(order.getRequestId());
        verify(orders).registerPublishAttempt(order.getRequestId());
        verify(producer).send(eq(request), any());
        verify(orders).markPublishSuccess(order.getRequestId());
        verify(orders, never()).failAwaitingTimeoutExhausted(any());
    }

    @Test
    void closesOrderAndNotifiesWhenRepublishFails() throws Exception {
        BotOrder order = order(4);
        when(orders.findOrdersAwaitingResult(any(Instant.class), eq(20)))
                .thenReturn(List.of(order));
        noOtherBuckets();

        OrderMessageRequest request = new OrderMessageRequest(
                order.getRequestId(), 111L, 456L, "items.xlsx", "application/zip", 3L);
        when(orders.loadSourcePayload(order))
                .thenReturn(new OrderFilePayload(request, new byte[]{1, 2, 3}));
        when(orders.claimNotification(order.getRequestId())).thenReturn(true);

        doThrow(new IllegalStateException("RabbitMQ недоступен"))
                .when(producer).send(any(), any());

        scheduler.checkAwaitingOrders();

        verify(orders).failAwaitingTimeoutExhausted(order.getRequestId());
        verify(sender).sendMessage(contains("1С не ответила"), eq(456L));
    }

    @Test
    void abandonsOrderWhenAttemptsExhausted() throws Exception {
        when(orders.findOrdersAwaitingResult(any(Instant.class), eq(20)))
                .thenReturn(List.of());
        when(orders.findAwaitingTimeoutOrders(20)).thenReturn(List.of());

        BotOrder abandoned = order(5);
        when(orders.findAbandonedAwaitingOrders(20)).thenReturn(List.of(abandoned));
        when(orders.claimNotification(abandoned.getRequestId())).thenReturn(true);

        scheduler.checkAwaitingOrders();

        verify(orders).failAwaitingTimeoutExhausted(abandoned.getRequestId());
        verify(sender).sendMessage(contains("Обратитесь к менеджеру"), eq(456L));
        verify(producer, never()).send(any(), any());
    }

    @Test
    void doesNotNotifyTwiceForSameOrder() {
        when(orders.findOrdersAwaitingResult(any(Instant.class), eq(20)))
                .thenReturn(List.of());
        when(orders.findAwaitingTimeoutOrders(20)).thenReturn(List.of());

        BotOrder abandoned = order(5);
        when(orders.findAbandonedAwaitingOrders(20)).thenReturn(List.of(abandoned));
        // Уведомление уже отправлялось ранее.
        when(orders.claimNotification(abandoned.getRequestId())).thenReturn(false);

        scheduler.checkAwaitingOrders();

        verify(orders).failAwaitingTimeoutExhausted(abandoned.getRequestId());
        verifyNoInteractions(sender);
    }

    @Test
    void skipsNotificationWhenOrderHasNoChatId() {
        when(orders.findOrdersAwaitingResult(any(Instant.class), eq(20)))
                .thenReturn(List.of());
        when(orders.findAwaitingTimeoutOrders(20)).thenReturn(List.of());

        BotOrder abandoned = order(5);
        abandoned.setChatId(null);
        when(orders.findAbandonedAwaitingOrders(20)).thenReturn(List.of(abandoned));

        scheduler.checkAwaitingOrders();

        verify(orders).failAwaitingTimeoutExhausted(abandoned.getRequestId());
        verifyNoInteractions(sender);
    }

    @Test
    void survivesRepositoryFailureDuringTimeoutScan() {
        when(orders.findOrdersAwaitingResult(any(Instant.class), eq(20)))
                .thenThrow(new IllegalStateException("БД недоступна"));

        // Планировщик не должен падать наружу.
        scheduler.checkAwaitingOrders();

        verify(orders, never()).markAwaitingTimeout(any());
    }
}