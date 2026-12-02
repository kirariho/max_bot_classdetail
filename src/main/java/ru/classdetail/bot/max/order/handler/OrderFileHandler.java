package ru.classdetail.bot.max.order.handler;

import org.springframework.stereotype.Service;
import ru.classdetail.bot.client.model.FileAttachment;
import ru.classdetail.bot.max.order.data.OrderMessageRequest;
import ru.classdetail.bot.max.order.model.BotOrder;
import ru.classdetail.bot.max.order.model.OrderStatus;
import ru.classdetail.bot.max.order.service.MaxFileDownloadService;
import ru.classdetail.bot.max.order.service.OrderRequestService;
import ru.classdetail.bot.max.product.OrderMessageProducer;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

@Service
public class OrderFileHandler {
    private static final String RABBIT_PUBLISH_FAILED = "RABBIT_PUBLISH_FAILED";
    private static final String ONE_C_RETRYABLE = "ONE_C_RETRYABLE";

    private final MaxFileDownloadService fileDownloadService;
    private final OrderMessageProducer orderMessageProducer;
    private final OrderRequestService orderRequestService;

    public OrderFileHandler(
            MaxFileDownloadService fileDownloadService,
            OrderMessageProducer orderMessageProducer,
            OrderRequestService orderRequestService){
        this.fileDownloadService = fileDownloadService;
        this.orderMessageProducer = orderMessageProducer;
        this.orderRequestService = orderRequestService;
    }

    public UUID handle(
            FileAttachment attachment,
            Long maxUserId,
            Long chatId,
            String maxMessageId
    ) {
        if (maxUserId == null || chatId == null) {
            throw new IllegalArgumentException(
                    "Не удалось определить пользователя или чат MAX."
            );
        }

        if (maxMessageId == null || maxMessageId.isBlank()) {
            throw new IllegalArgumentException(
                    "У сообщения MAX отсутствует mid, невозможно обеспечить идемпотентность заказа."
            );
        }

        String contentType = validateAndResolveContentType(attachment);

        byte[] bytes = fileDownloadService.download(attachment);

        if (bytes.length != attachment.getSize()) {
            throw new IllegalStateException(
                    "Размер скачанного Excel не совпадает с размером вложения MAX."
            );
        }

        UUID requestId = createRequestId(maxUserId, chatId, maxMessageId);

        BotOrder existingOrder = findExistingOrder(requestId);

        if (existingOrder != null && !isRepublishRequired(existingOrder)) {
            return requestId;
        }

        String filename = attachment.getFilename();

        if (existingOrder == null) {
            orderRequestService.createOrder(
                    requestId,
                    maxUserId,
                    chatId,
                    filename,
                    contentType,
                    bytes
            );
        }

        try {
            OrderMessageRequest request = new OrderMessageRequest(
                    requestId,
                    maxUserId,
                    chatId,
                    filename,
                    contentType,
                    bytes.length
            );

            orderRequestService.registerPublishAttempt(requestId);

            try {
                orderMessageProducer.send(request, bytes);
                orderRequestService.markPublishSuccess(requestId);
                return requestId;
            } catch (RuntimeException e) {
                orderRequestService.markPublishFailure(requestId);
                throw e;
            }

        } catch (RuntimeException e) {
            orderRequestService.updateStatus(
                    requestId,
                    OrderStatus.FAILED,
                    RABBIT_PUBLISH_FAILED
            );

            throw e;
        }
    }

    private UUID createRequestId(
            Long maxUserId,
            Long chatId,
            String maxMessageId
    ) {
        return UUID.nameUUIDFromBytes(
                buildIdempotencyKey(maxUserId, chatId, maxMessageId)
                        .getBytes(StandardCharsets.UTF_8)
        );
    }

    /**
     * Ключ идемпотентности заказа. Включены и chatId, и maxUserId, и mid:
     * один и тот же mid в разных чатах или от разных пользователей
     * не должен давать совпадающий requestId.
     */
    private String buildIdempotencyKey(
            Long maxUserId,
            Long chatId,
            String maxMessageId
    ) {
        return "max-order:v2:" + maxUserId + ":" + chatId + ":" + maxMessageId;
    }

    private BotOrder findExistingOrder(UUID requestId) {
        try {
            return orderRequestService.findByRequestId(requestId);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private boolean isRepublishRequired(BotOrder order) {
        if (OrderStatus.PENDING.name().equals(order.getStatus())) {
            return true;
        }

        if (!OrderStatus.FAILED.name().equals(order.getStatus())) {
            return false;
        }

        return RABBIT_PUBLISH_FAILED.equals(order.getFailReason())
                || ONE_C_RETRYABLE.equals(order.getFailReason());
    }

    private String validateAndResolveContentType(FileAttachment attachment) {
        if (attachment == null) {
            throw new IllegalArgumentException(
                    "Файл не найден во вложениях сообщения."
            );
        }

        if (attachment.getFilename() == null
                || attachment.getFilename().isBlank()) {
            throw new IllegalArgumentException(
                    "У файла отсутствует имя."
            );
        }

        if (attachment.getFilename().length() > 100) {
            throw new IllegalArgumentException(
                    "Имя файла превышает 100 символов."
            );
        }

        if (attachment.getSize() == null || attachment.getSize() <= 0) {
            throw new IllegalArgumentException(
                    "Некорректный размер файла."
            );
        }

        return resolveContentType(attachment.getFilename());
    }

    private String resolveContentType(String filename) {
        String normalizedFilename = filename.toLowerCase(Locale.ROOT);

        if (normalizedFilename.endsWith(".xlsx")) {
            return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        }

        if (normalizedFilename.endsWith(".xls")) {
            return "application/vnd.ms-excel";
        }

        throw new IllegalArgumentException(
                "Поддерживаются только файлы Excel: .xlsx и .xls"
        );
    }

}
