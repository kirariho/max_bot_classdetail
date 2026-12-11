package ru.classdetail.bot.max.service.scheduler;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ru.classdetail.bot.max.order.model.BotOrder;
import ru.classdetail.bot.max.order.service.OrderRequestService;
import ru.classdetail.bot.max.product.OrderMessageProducer;
import ru.classdetail.bot.max.service.sender.MessageSender;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Обнаруживает заказы, по которым 1С не прислала ни ORDER_RESULT, ни ORDER_ERROR
 * за отведённое окно, и переотправляет их с тем же requestId.
 *
 * Это отдельный механизм, не заменяемый RabbitMQ ACK и не заменяющий
 * повторную публикацию при ошибках публикации: ACK подтверждает,
 * что consumer получил сообщение, но ничего не говорит о том,
 * сформировала ли 1С заказ.
 *
 * Идемпотентность обеспечивается контрактом: 1С по повторному requestId
 * обязана вернуть ранее сформированный результат, не создавая второй документ.
 */
@Slf4j
@Component
public class OrderResultTimeoutScheduler {

    private final OrderRequestService orderRequestService;
    private final OrderMessageProducer orderMessageProducer;
    private final MessageSender messageSender;
    private final long timeoutSeconds;
    private final int batchSize;

    public OrderResultTimeoutScheduler(
            OrderRequestService orderRequestService,
            OrderMessageProducer orderMessageProducer,
            MessageSender messageSender,
            @Value("${bot.order.result-timeout-seconds:600}") long timeoutSeconds,
            @Value("${bot.order.timeout-batch-size:20}") int batchSize) {
        this.orderRequestService = orderRequestService;
        this.orderMessageProducer = orderMessageProducer;
        this.messageSender = messageSender;
        this.timeoutSeconds = timeoutSeconds;
        this.batchSize = batchSize;
    }

    @Scheduled(
            fixedDelayString = "${bot.order.timeout-check-interval-ms:60000}",
            initialDelayString = "${bot.order.timeout-initial-delay-ms:60000}"
    )
    public void checkAwaitingOrders() {
        Instant sentBefore = Instant.now().minus(timeoutSeconds, ChronoUnit.SECONDS);

        try {
            for (BotOrder order
                    : orderRequestService.findOrdersAwaitingResult(sentBefore, batchSize)) {
                handleTimeout(order);
            }
        } catch (RuntimeException e) {
            log.error("Ошибка проверки timeout ожидания ответа 1С.", e);
            return;
        }

        try {
            for (BotOrder order
                    : orderRequestService.findAwaitingTimeoutOrders(batchSize)) {
                republish(order);
            }

            for (BotOrder order
                    : orderRequestService.findAbandonedAwaitingOrders(batchSize)) {
                abandon(order);
            }
        } catch (RuntimeException e) {
            log.error("Ошибка повторной отправки заказов по timeout.", e);
        }
    }

    private void handleTimeout(BotOrder order) {
        orderRequestService.markAwaitingTimeout(order.getRequestId());

        log.warn(
                "1С не ответила за {} c, заказ будет переотправлен. requestId={}, attempts={}",
                timeoutSeconds,
                order.getRequestId(),
                order.getPublishAttempts()
        );

        republish(order);
    }

    private void republish(BotOrder order) {
        try {
            var payload = orderRequestService.loadSourcePayload(order);

            orderRequestService.registerPublishAttempt(order.getRequestId());
            orderMessageProducer.send(payload.request(), payload.bytes());
            orderRequestService.markPublishSuccess(order.getRequestId());

            log.info(
                    "Заказ переотправлен после timeout ожидания. requestId={}",
                    order.getRequestId()
            );
        } catch (RuntimeException e) {
            log.error(
                    "Не удалось переотправить заказ после timeout. requestId={}",
                    order.getRequestId(),
                    e
            );

            orderRequestService.failAwaitingTimeoutExhausted(order.getRequestId());
            notifyUserOrderFailed(order);
        }
    }

    private void abandon(BotOrder order) {
        orderRequestService.failAwaitingTimeoutExhausted(order.getRequestId());

        log.error(
                "Заказ закрыт: 1С не ответила, попытки исчерпаны. requestId={}",
                order.getRequestId()
        );

        notifyUserOrderFailed(order);
    }

    private void notifyUserOrderFailed(BotOrder order) {
        Long chatId = order.getChatId();

        if (chatId == null) {
            log.warn(
                    "Нельзя уведомить пользователя: у заказа нет chatId. requestId={}",
                    order.getRequestId()
            );
            return;
        }

        if (!orderRequestService.claimResultProcessing(order.getRequestId())) {
            return;
        }

        try {
            messageSender.sendMessage(
                    "Не удалось получить результат обработки заказа: 1С не ответила. "
                            + "Обратитесь к менеджеру.",
                    chatId
            );
            messageSender.sendMainMenu(chatId);
        } catch (Exception e) {
            log.error(
                    "Не удалось уведомить пользователя о неуспешной обработке заказа. chatId={}",
                    chatId,
                    e
            );
        }
    }
}
