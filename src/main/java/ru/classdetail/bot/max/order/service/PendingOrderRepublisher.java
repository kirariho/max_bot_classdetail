package ru.classdetail.bot.max.order.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ru.classdetail.bot.max.order.data.OrderFilePayload;
import ru.classdetail.bot.max.order.model.BotOrder;
import ru.classdetail.bot.max.order.model.OrderStatus;
import ru.classdetail.bot.max.product.OrderMessageProducer;

@Slf4j
@Component
public class PendingOrderRepublisher {

    private final OrderRequestService orderRequestService;
    private final OrderMessageProducer producer;

    public PendingOrderRepublisher(
            OrderRequestService orderRequestService,
            OrderMessageProducer producer
    ) {
        this.orderRequestService = orderRequestService;
        this.producer = producer;
    }

    @Scheduled(fixedDelayString = "${bot.order.publish-retry-delay-ms:60000}")
    public void republishPendingOrders() {
        for (BotOrder order : orderRequestService.findOrdersForRepublish()) {
            republish(order);
        }
    }

    private void republish(BotOrder order) {
        OrderFilePayload payload;

        try {
            payload = orderRequestService.loadSourcePayload(order);
        } catch (RuntimeException e) {
            log.error(
                    "Не удалось загрузить исходный файл заказа requestId={}",
                    order.getRequestId(),
                    e
            );
            return;
        }

        try {
            orderRequestService.registerPublishAttempt(order.getRequestId());

            producer.send(payload.request(), payload.bytes());

            orderRequestService.markPublishSuccess(order.getRequestId());

            log.info(
                    "Повторно опубликован заказ requestId={}",
                    order.getRequestId()
            );

        } catch (RuntimeException e) {
            try {
                orderRequestService.markPublishFailure(order.getRequestId());
            } catch (RuntimeException statusException) {
                e.addSuppressed(statusException);
            }

            log.error(
                    "Не удалось повторно опубликовать заказ requestId={}",
                    order.getRequestId(),
                    e
            );
        }
    }

}
