package ru.classdetail.bot.max.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.stereotype.Service;
import ru.classdetail.bot.max.order.data.OrderJsonError;
import ru.classdetail.bot.max.order.data.OrderJsonResult;
import ru.classdetail.bot.max.order.model.BotOrder;
import ru.classdetail.bot.max.order.model.OrderStatus;
import ru.classdetail.bot.max.order.model.StoredFile;
import ru.classdetail.bot.max.service.sender.MessageSender;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Slf4j
@Service
public class OrderResultProcessor {

    private static final String ORDER_RESULT = "ORDER_RESULT";
    private static final String ORDER_ERROR = "ORDER_ERROR";

    private static final String ONE_C_RETRYABLE = "ONE_C_RETRYABLE";
    private static final String ONE_C_ERROR = "ONE_C_ERROR";

    private static final String ZIP_CONTENT_TYPE = "application/zip";
    private static final String JSON_CONTENT_TYPE = "application/json";

    /*
     * MIME-тип Excel-файла, который вложен в ответный ZIP от 1С
     * и отправляется пользователю вместо архива.
     */
    private static final String EXCEL_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private static final String RESULT_XLSX_NAME = "order-result.xlsx";
    private static final String RESULT_JSON_NAME = "order_result.json";

    private static final long MAX_ZIP_BYTES = 20L * 1024 * 1024;
    private static final long MAX_ZIP_UNCOMPRESSED_BYTES = 20L * 1024 * 1024;

    private final ObjectMapper objectMapper;
    private final OrderRequestService orderRequestService;
    private final MaxFileUploadService maxFileUploadService;
    private final MessageSender messageSender;

    public OrderResultProcessor(
            ObjectMapper objectMapper,
            OrderRequestService orderRequestService,
            MaxFileUploadService maxFileUploadService,
            MessageSender messageSender){
        this.maxFileUploadService = maxFileUploadService;
        this.messageSender = messageSender;
        this.objectMapper = objectMapper;
        this.orderRequestService = orderRequestService;
    }

    public void process(Message message) {
        if (message == null || message.getBody() == null
                || message.getBody().length == 0) {
            throw new IllegalArgumentException(
                    "Получено пустое сообщение от 1С."
            );
        }

        String correlationId =
                message.getMessageProperties().getCorrelationId();

        if (correlationId == null || correlationId.isBlank()) {
            throw new IllegalArgumentException(
                    "В ответе 1С отсутствует correlation_id."
            );
        }

        UUID requestId;

        try {
            requestId = UUID.fromString(correlationId);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Некорректный correlation_id в ответе 1С.",
                    e
            );
        }

        String headerRequestId = stringHeader(message, "requestId");

        if (headerRequestId == null
                || !requestId.toString().equals(headerRequestId)) {
            throw new IllegalArgumentException(
                    "requestId отсутствует или не совпадает с correlation_id."
            );
        }

        if (!"1".equals(stringHeader(message, "contractVersion"))) {
            throw new IllegalArgumentException(
                    "Неподдерживаемая версия RabbitMQ-контракта."
            );
        }

        BotOrder order = orderRequestService.findByRequestId(requestId);

        if (OrderStatus.COMPLETED.name().equals(order.getStatus())) {
            log.info(
                    "Результат заказа уже обработан. requestId={}",
                    requestId
            );
            return;
        }

        if (OrderStatus.FAILED.name().equals(order.getStatus())
                && ONE_C_ERROR.equals(order.getFailReason())) {
            log.info(
                    "Окончательная ошибка заказа уже обработана. requestId={}",
                    requestId
            );
            return;
        }

        /*
         * Блокируем заказ на время обработки и заодно проверяем,
         * не успела ли другая реплика приложения обработать этот же
         * результат. Без этого повторная доставка одного сообщения
         * RabbitMQ двумя consumer'ами привела бы к дублю уведомления.
         */
        if (!orderRequestService.claimResultProcessing(requestId)) {
            return;
        }

        String messageType = stringHeader(message, "messageType");

        if (ORDER_ERROR.equals(messageType)) {
            validateContentType(message, JSON_CONTENT_TYPE);
            processError(order, message.getBody());
            return;
        }

        if (!ORDER_RESULT.equals(messageType)) {
            throw new IllegalArgumentException(
                    "Неизвестный messageType ответа 1С: " + messageType
            );
        }

        validateContentType(message, ZIP_CONTENT_TYPE);
        validateFileSizeHeader(message);

        orderRequestService.updateStatus(
                requestId,
                OrderStatus.PROCESSING,
                null
        );

        processZip(order, requestId, message.getBody());
    }

    private void processZip(
            BotOrder order,
            UUID requestId,
            byte[] zipBytes
    ) {
        if (zipBytes == null || zipBytes.length == 0) {
            throw new IllegalArgumentException(
                    "1С вернула пустой ZIP."
            );
        }

        if (zipBytes.length > MAX_ZIP_BYTES) {
            throw new IllegalArgumentException(
                    "ZIP от 1С превышает допустимый размер 20 МБ."
            );
        }

        Map<String, byte[]> entries = unzip(zipBytes);

        byte[] resultXlsx = entries.get(RESULT_XLSX_NAME);
        byte[] jsonBytes = entries.get(RESULT_JSON_NAME);

        if (resultXlsx == null || jsonBytes == null) {
            throw new IllegalArgumentException(
                    "В ZIP должны присутствовать "
                            + RESULT_XLSX_NAME + " и " + RESULT_JSON_NAME
            );
        }

        OrderJsonResult result;

        try {
            result = objectMapper.readValue(
                    jsonBytes,
                    OrderJsonResult.class
            );
        } catch (IOException e) {
            throw new IllegalArgumentException(
                    "JSON внутри ZIP имеет неверный формат.",
                    e
            );
        }

        validateResult(result);

        /*
         * Исходный ZIP сохраняем как есть — он нужен для повторной
         * обработки и аудита. В MAX же уходит не он, а вложенный
         * order-result.xlsx: пользователю нужен файл заказа, а не архив.
         */
        StoredFile resultFile = orderRequestService.saveResultFile(
                order,
                "order_result.zip",
                zipBytes
        );

        String token = resultFile.getMaxToken();

        if (token == null || token.isBlank()) {
            token = maxFileUploadService.upload(
                    resultXlsx,
                    "order-result.xlsx",
                    EXCEL_CONTENT_TYPE
            );

            orderRequestService.saveMaxFileToken(
                    resultFile.getId(),
                    requestId,
                    token
            );
        }

        String summary = formatSummary(result);

        /*
         * Подход at-least-once: сначала отправляем файл пользователю,
         * и только после успешной отправки помечаем уведомление.
         * Если отправка упадёт, отметка не ставится, и повторная
         * обработка сообщения отправит файл заново.
         */
        try {
            messageSender.sendFile(
                    summary,
                    token,
                    order.getChatId()
            );
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Не удалось отправить результат заказа пользователю MAX.",
                    e
            );
        }

        orderRequestService.markNotified(requestId);

        orderRequestService.markResultProcessed(
                requestId,
                OrderStatus.COMPLETED
        );
        sendMainMenuAfterOrder(order.getChatId(), requestId);

        log.info(
                "Результат заказа успешно обработан. requestId={}",
                requestId
        );
    }

    private void processError(BotOrder order, byte[] body) {
        OrderJsonError error;

        try {
            error = objectMapper.readValue(
                    body,
                    OrderJsonError.class
            );
        } catch (IOException e) {
            throw new IllegalArgumentException(
                    "Не удалось прочитать JSON ошибки от 1С.",
                    e
            );
        }

        if (error == null
                || error.requestId() == null
                || !error.requestId().equals(order.getRequestId())) {
            throw new IllegalArgumentException(
                    "requestId в ORDER_ERROR отсутствует или не совпадает с заказом."
            );
        }

        String errorCode = safeErrorCode(error.errorCode());

        if (error.retryable()) {
            orderRequestService.scheduleOneCRetry(order.getRequestId());

            log.warn(
                    "1С вернула временную ошибку. requestId={}, errorCode={}",
                    order.getRequestId(),
                    error.errorCode()
            );

            return;
        }

        orderRequestService.markFinalOneCFailure(
                order.getRequestId(),
                error.errorCode()
        );

        try {
            messageSender.sendMessage(
                    "Не удалось обработать заказ в 1С.\n"
                            + "\nПричина: " + safeText(error.message()),
                    order.getChatId()
            );
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Не удалось отправить сообщение об ошибке заказа пользователю MAX.",
                    e
            );
        }

        /*
         * Отметка ставится после успешной отправки, как и для ORDER_RESULT.
         */
        orderRequestService.markNotified(order.getRequestId());

        orderRequestService.markResultProcessed(
                order.getRequestId(),
                OrderStatus.FAILED
        );
        sendMainMenuAfterOrder(order.getChatId(), order.getRequestId());

        log.warn(
                "Заказ завершился окончательной ошибкой 1С. requestId={}, errorCode={}",
                order.getRequestId(),
                errorCode
        );
    }

    private void sendMainMenuAfterOrder(Long chatId, UUID requestId) {
        try {
            messageSender.sendMainMenu(chatId);
        } catch (Exception e) {
            // Результат заказа уже отправлен и зафиксирован. Ошибка меню
            // не должна повторно доставить файл или сообщение об ошибке.
            log.error("Не удалось отправить меню после обработки заказа. requestId={}, chatId={}",
                    requestId, chatId, e);
        }
    }

    private Map<String, byte[]> unzip(byte[] zipBytes) {
        Map<String, byte[]> entries = new HashMap<>();

        long totalUncompressedBytes = 0;

        try (ZipInputStream zip = new ZipInputStream(
                new ByteArrayInputStream(zipBytes)
        )) {
            ZipEntry entry;

            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }

                String name = entry.getName();

                if (name.contains("/")
                        || name.contains("\\")
                        || name.startsWith(".")) {
                    throw new IllegalArgumentException(
                            "Недопустимое имя файла внутри ZIP."
                    );
                }

                if (!RESULT_XLSX_NAME.equals(name)
                        && !RESULT_JSON_NAME.equals(name)) {
                    throw new IllegalArgumentException(
                            "Неожиданный файл внутри ZIP: " + name
                    );
                }

                if (entries.containsKey(name)) {
                    throw new IllegalArgumentException(
                            "ZIP содержит дублирующийся файл: " + name
                    );
                }

                ByteArrayOutputStream out = new ByteArrayOutputStream();

                byte[] buffer = new byte[8192];
                int read;

                while ((read = zip.read(buffer)) != -1) {
                    totalUncompressedBytes += read;

                    if (totalUncompressedBytes
                            > MAX_ZIP_UNCOMPRESSED_BYTES) {
                        throw new IllegalArgumentException(
                                "Распакованный ZIP превышает лимит 20 МБ."
                        );
                    }

                    out.write(buffer, 0, read);
                }

                entries.put(name, out.toByteArray());
                zip.closeEntry();
            }

        } catch (IOException e) {
            throw new IllegalArgumentException(
                    "Не удалось распаковать ZIP от 1С.",
                    e
            );
        }

        return entries;
    }

    private void validateResult(OrderJsonResult result) {
        if (result == null
                || result.notFoundItems() == null
                || result.notAvailableItems() == null) {
            throw new IllegalArgumentException(
                    "В JSON должны присутствовать массивы "
                            + "notFoundItems и notAvailableItems."
            );
        }

        for (String article : result.notFoundItems()) {
            if (article == null || article.isBlank()) {
                throw new IllegalArgumentException(
                        "В notFoundItems обнаружен пустой артикул."
                );
            }
        }

        for (OrderJsonResult.NotAvailableItem item
                : result.notAvailableItems()) {
            if (item == null
                    || item.article() == null
                    || item.article().isBlank()
                    || item.count() <= 0) {
                throw new IllegalArgumentException(
                        "Некорректная позиция в notAvailableItems."
                );
            }
        }
    }

    private void validateContentType(Message message, String expected) {
        String actual = message.getMessageProperties().getContentType();

        if (!expected.equalsIgnoreCase(actual)) {
            throw new IllegalArgumentException(
                    "Для " + stringHeader(message, "messageType")
                            + " ожидается content_type=" + expected
                            + ", получен: " + actual
            );
        }
    }

    private void validateFileSizeHeader(Message message) {
        Object fileSizeHeader =
                message.getMessageProperties().getHeaders().get("fileSize");

        if (fileSizeHeader == null) {
            throw new IllegalArgumentException(
                    "В ответе 1С отсутствует заголовок fileSize."
            );
        }

        long declaredSize;

        try {
            declaredSize = Long.parseLong(fileSizeHeader.toString());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "Некорректное значение fileSize в ответе 1С.",
                    e
            );
        }

        if (declaredSize != message.getBody().length) {
            throw new IllegalArgumentException(
                    "fileSize в заголовке не совпадает с размером ZIP."
            );
        }
    }

    private String formatSummary(OrderJsonResult result) {
        StringBuilder text = new StringBuilder(
                "Заказ обработан 1С.\n"
        );

        if (result.notFoundItems().isEmpty()
                && result.notAvailableItems().isEmpty()) {
            return text.append(
                    "Все позиции доступны в запрошенном количестве."
            ).toString();
        }

        if (!result.notFoundItems().isEmpty()) {
            text.append("Не найдены: ")
                    .append(String.join(", ", result.notFoundItems()))
                    .append(".\n");
        }

        if (!result.notAvailableItems().isEmpty()) {
            text.append("Недостаточное количество:\n");

            for (OrderJsonResult.NotAvailableItem item
                    : result.notAvailableItems()) {
                text.append(item.article())
                        .append(" - не хватает ")
                        .append(item.count())
                        .append(" шт.\n");
            }
        }

        return text.toString();
    }

    private String stringHeader(Message message, String name) {
        Object value = message.getMessageProperties()
                .getHeaders()
                .get(name);

        return value == null ? null : value.toString();
    }

    private String safeText(String value) {
        return value == null || value.isBlank()
                ? "Неизвестная ошибка 1С."
                : value;
    }

    private String safeErrorCode(String value) {
        return value == null || value.isBlank()
                ? "ONE_C_ERROR"
                : value;
    }


}
