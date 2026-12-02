package ru.classdetail.bot;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import ru.classdetail.bot.max.order.model.BotOrder;
import ru.classdetail.bot.max.order.model.OrderStatus;
import ru.classdetail.bot.max.order.service.MaxFileUploadService;
import ru.classdetail.bot.max.order.service.OrderRequestService;
import ru.classdetail.bot.max.order.service.OrderResultProcessor;
import ru.classdetail.bot.max.service.sender.MessageSender;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Проверки входного контракта ответа 1С: обязательные заголовки,
 * совпадение идентификаторов, состав ZIP и валидация JSON.
 *
 * Отдельный класс, потому что это проверки «на входе», а не сценарии
 * обработки: каждое нарушение должно приводить к отказу до записи
 * в базу и до отправки чего-либо пользователю.
 */
class OrderResultProcessorValidationTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final OrderRequestService orders = mock(OrderRequestService.class);
    private final MaxFileUploadService upload = mock(MaxFileUploadService.class);
    private final MessageSender sender = mock(MessageSender.class);
    private final OrderResultProcessor processor =
            new OrderResultProcessor(objectMapper, orders, upload, sender);

    private static MessageProperties resultProperties(UUID requestId, String contentType) {
        MessageProperties properties = new MessageProperties();
        properties.setCorrelationId(requestId.toString());
        properties.setContentType(contentType);
        properties.setHeader("contractVersion", "1");
        properties.setHeader("requestId", requestId.toString());
        properties.setHeader("messageType", "ORDER_RESULT");
        return properties;
    }

    private static byte[] zip(String xlsxName, byte[] xlsx, String jsonName, String json) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(out)) {
                zip.putNextEntry(new ZipEntry(xlsxName));
                zip.write(xlsx);
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry(jsonName));
                zip.write(json.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] validZip(String json) {
        return zip("order-result.xlsx", new byte[]{1, 2}, "order_result.json", json);
    }

    private Message resultMessage(UUID requestId, byte[] body, MessageProperties properties) {
        properties.setHeader("fileSize", (long) body.length);
        return new Message(body, properties);
    }

    private BotOrder order(UUID requestId, String status) {
        BotOrder order = new BotOrder();
        order.setRequestId(requestId);
        order.setChatId(456L);
        order.setStatus(status);
        return order;
    }

    @Test
    void rejectsEmptyMessage() {
        assertThrows(IllegalArgumentException.class,
                () -> processor.process(null));
        assertThrows(IllegalArgumentException.class,
                () -> processor.process(new Message(new byte[0], new MessageProperties())));
        verifyNoInteractions(orders, upload, sender);
    }

    @Test
    void rejectsMissingCorrelationId() {
        MessageProperties properties = new MessageProperties();
        properties.setHeader("messageType", "ORDER_RESULT");

        assertThrows(IllegalArgumentException.class,
                () -> processor.process(new Message(new byte[]{1}, properties)));
        verifyNoInteractions(orders, upload, sender);
    }

    @Test
    void rejectsMalformedCorrelationId() {
        MessageProperties properties = new MessageProperties();
        properties.setCorrelationId("not-a-uuid");
        properties.setHeader("requestId", "not-a-uuid");
        properties.setHeader("messageType", "ORDER_RESULT");

        assertThrows(IllegalArgumentException.class,
                () -> processor.process(new Message(new byte[]{1}, properties)));
        verifyNoInteractions(orders, upload, sender);
    }

    @Test
    void rejectsRequestIdMismatchWithCorrelationId() {
        UUID requestId = UUID.randomUUID();
        MessageProperties properties = resultProperties(requestId, "application/zip");
        properties.setHeader("requestId", UUID.randomUUID().toString());

        assertThrows(IllegalArgumentException.class,
                () -> processor.process(new Message(new byte[]{1}, properties)));
        verifyNoInteractions(orders, upload, sender);
    }

    @Test
    void rejectsUnsupportedContractVersion() {
        UUID requestId = UUID.randomUUID();
        MessageProperties properties = resultProperties(requestId, "application/zip");
        properties.setHeader("contractVersion", "2");

        assertThrows(IllegalArgumentException.class,
                () -> processor.process(new Message(new byte[]{1}, properties)));
        verifyNoInteractions(orders, upload, sender);
    }

    @Test
    void rejectsUnknownMessageType() {
        UUID requestId = UUID.randomUUID();
        when(orders.findByRequestId(requestId))
                .thenReturn(order(requestId, OrderStatus.SENT.name()));
        when(orders.claimResultProcessing(requestId)).thenReturn(true);

        MessageProperties properties = resultProperties(requestId, "application/zip");
        properties.setHeader("messageType", "SOMETHING_ELSE");

        assertThrows(IllegalArgumentException.class,
                () -> processor.process(new Message(new byte[]{1}, properties)));
        verifyNoInteractions(sender, upload);
    }

    @Test
    void rejectsWrongContentTypeForOrderResult() {
        UUID requestId = UUID.randomUUID();
        when(orders.findByRequestId(requestId))
                .thenReturn(order(requestId, OrderStatus.SENT.name()));
        when(orders.claimResultProcessing(requestId)).thenReturn(true);

        MessageProperties properties = resultProperties(requestId, "application/json");
        properties.setHeader("fileSize", 1L);

        assertThrows(IllegalArgumentException.class,
                () -> processor.process(new Message(new byte[]{1}, properties)));
        verifyNoInteractions(sender, upload);
    }

    @Test
    void rejectsMissingFileSizeHeader() {
        UUID requestId = UUID.randomUUID();
        when(orders.findByRequestId(requestId))
                .thenReturn(order(requestId, OrderStatus.SENT.name()));
        when(orders.claimResultProcessing(requestId)).thenReturn(true);

        MessageProperties properties = resultProperties(requestId, "application/zip");
        Message message = new Message(new byte[]{1, 2}, properties);

        assertThrows(IllegalArgumentException.class,
                () -> processor.process(message));
        verifyNoInteractions(sender, upload);
    }

    @Test
    void rejectsFileSizeMismatch() {
        UUID requestId = UUID.randomUUID();
        when(orders.findByRequestId(requestId))
                .thenReturn(order(requestId, OrderStatus.SENT.name()));
        when(orders.claimResultProcessing(requestId)).thenReturn(true);

        MessageProperties properties = resultProperties(requestId, "application/zip");
        properties.setHeader("fileSize", 999L);

        assertThrows(IllegalArgumentException.class,
                () -> processor.process(new Message(new byte[]{1, 2}, properties)));
        verifyNoInteractions(sender, upload);
    }

    @Test
    void rejectsZipWithoutRequiredEntries() {
        UUID requestId = UUID.randomUUID();
        when(orders.findByRequestId(requestId))
                .thenReturn(order(requestId, OrderStatus.SENT.name()));
        when(orders.claimResultProcessing(requestId)).thenReturn(true);

        byte[] body = zip("only.xlsx", new byte[]{1}, "other.json", "{}");
        MessageProperties properties = resultProperties(requestId, "application/zip");

        assertThrows(IllegalArgumentException.class,
                () -> processor.process(resultMessage(requestId, body, properties)));
        verifyNoInteractions(sender, upload);
    }

    @Test
    void rejectsBrokenJsonInsideZip() {
        UUID requestId = UUID.randomUUID();
        when(orders.findByRequestId(requestId))
                .thenReturn(order(requestId, OrderStatus.SENT.name()));
        when(orders.claimResultProcessing(requestId)).thenReturn(true);

        byte[] body = validZip("{not-json");
        MessageProperties properties = resultProperties(requestId, "application/zip");

        assertThrows(IllegalArgumentException.class,
                () -> processor.process(resultMessage(requestId, body, properties)));
        verifyNoInteractions(sender, upload);
    }

    @Test
    void rejectsNegativeCountInNotAvailableItems() {
        UUID requestId = UUID.randomUUID();
        when(orders.findByRequestId(requestId))
                .thenReturn(order(requestId, OrderStatus.SENT.name()));
        when(orders.claimResultProcessing(requestId)).thenReturn(true);

        byte[] body = validZip(
                "{\"notFoundItems\":[],\"notAvailableItems\":[{\"article\":\"ART-1\",\"count\":0}]}");
        MessageProperties properties = resultProperties(requestId, "application/zip");

        assertThrows(IllegalArgumentException.class,
                () -> processor.process(resultMessage(requestId, body, properties)));
        verifyNoInteractions(sender, upload);
    }

    @Test
    void skipsWhenResultAlreadyCompleted() {
        UUID requestId = UUID.randomUUID();
        when(orders.findByRequestId(requestId))
                .thenReturn(order(requestId, OrderStatus.COMPLETED.name()));

        MessageProperties properties = resultProperties(requestId, "application/zip");
        processor.process(resultMessage(requestId, new byte[]{1, 2}, properties));

        verify(orders, never()).claimResultProcessing(any());
        verifyNoInteractions(sender, upload);
    }

    @Test
    void skipsWhenFinalErrorAlreadyProcessed() {
        UUID requestId = UUID.randomUUID();
        BotOrder failed = order(requestId, OrderStatus.FAILED.name());
        failed.setFailReason("ONE_C_ERROR");
        when(orders.findByRequestId(requestId)).thenReturn(failed);

        MessageProperties properties = resultProperties(requestId, "application/json");
        properties.setHeader("messageType", "ORDER_ERROR");
        properties.setHeader("fileSize", 0L);

        processor.process(new Message("{}".getBytes(StandardCharsets.UTF_8), properties));

        verify(orders, never()).claimResultProcessing(any());
        verifyNoInteractions(sender, upload);
    }
}