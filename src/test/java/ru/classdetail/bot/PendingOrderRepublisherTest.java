package ru.classdetail.bot;

import org.junit.jupiter.api.Test;
import ru.classdetail.bot.max.order.data.OrderFilePayload;
import ru.classdetail.bot.max.order.data.OrderMessageRequest;
import ru.classdetail.bot.max.order.model.BotOrder;
import ru.classdetail.bot.max.order.service.OrderRequestService;
import ru.classdetail.bot.max.order.service.PendingOrderRepublisher;
import ru.classdetail.bot.max.product.OrderMessageProducer;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Повторная публикация заказов, у которых не удалась отправка.
 * Ключевое требование: сбой одного заказа не должен мешать
 * обработке остальных.
 */
class PendingOrderRepublisherTest {

    private final OrderRequestService orders = mock(OrderRequestService.class);
    private final OrderMessageProducer producer = mock(OrderMessageProducer.class);
    private final PendingOrderRepublisher republisher =
            new PendingOrderRepublisher(orders, producer);

    private static BotOrder order() {
        BotOrder order = new BotOrder();
        order.setId(1L);
        order.setRequestId(UUID.randomUUID());
        return order;
    }

    private static OrderFilePayload payload(BotOrder order) {
        return new OrderFilePayload(
                new OrderMessageRequest(order.getRequestId(), 111L, 456L,
                        "items.xlsx", "application/zip", 3L),
                new byte[]{1, 2, 3});
    }

    @Test
    void republishesAndMarksSuccess() {
        BotOrder order = order();
        when(orders.findOrdersForRepublish()).thenReturn(List.of(order));
        when(orders.loadSourcePayload(order)).thenReturn(payload(order));

        republisher.republishPendingOrders();

        verify(orders).registerPublishAttempt(order.getRequestId());
        verify(producer).send(any(OrderMessageRequest.class), any());
        verify(orders).markPublishSuccess(order.getRequestId());
    }

    @Test
    void marksPublishFailureWhenBrokerRejects() {
        BotOrder order = order();
        when(orders.findOrdersForRepublish()).thenReturn(List.of(order));
        when(orders.loadSourcePayload(order)).thenReturn(payload(order));
        doThrow(new IllegalStateException("RabbitMQ недоступен"))
                .when(producer).send(any(), any());

        republisher.republishPendingOrders();

        verify(orders).markPublishFailure(order.getRequestId());
        verify(orders, never()).markPublishSuccess(any());
    }

    @Test
    void skipsOrderWhoseSourceFileIsMissing() {
        BotOrder order = order();
        when(orders.findOrdersForRepublish()).thenReturn(List.of(order));
        when(orders.loadSourcePayload(order))
                .thenThrow(new IllegalArgumentException("нет исходного файла"));

        republisher.republishPendingOrders();

        verify(orders, never()).registerPublishAttempt(any());
        verifyNoInteractions(producer);
    }

    @Test
    void continuesWithNextOrderAfterFailure() {
        BotOrder broken = order();
        BotOrder healthy = order();
        when(orders.findOrdersForRepublish()).thenReturn(List.of(broken, healthy));
        when(orders.loadSourcePayload(broken)).thenReturn(payload(broken));
        when(orders.loadSourcePayload(healthy)).thenReturn(payload(healthy));
        doThrow(new IllegalStateException("RabbitMQ недоступен"))
                .when(producer).send(argThat(request ->
                        request != null && broken.getRequestId().equals(request.requestId())), any());

        republisher.republishPendingOrders();

        verify(orders).markPublishFailure(broken.getRequestId());
        verify(orders).markPublishSuccess(healthy.getRequestId());
    }
}