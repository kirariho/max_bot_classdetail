package ru.classdetail.bot;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import ru.classdetail.bot.max.order.model.BotOrder;
import ru.classdetail.bot.max.order.model.OrderStatus;
import ru.classdetail.bot.max.order.model.StoredFile;
import ru.classdetail.bot.max.order.service.MaxFileUploadService;
import ru.classdetail.bot.max.order.service.OrderRequestService;
import ru.classdetail.bot.max.order.service.OrderResultProcessor;
import ru.classdetail.bot.max.service.sender.MessageSender;

import java.io.ByteArrayOutputStream;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OrderResultProcessorTest {
    @Test
    void processesZipAndSendsItToMax() throws Exception {
        UUID requestId = UUID.randomUUID();
        BotOrder order = new BotOrder();
        order.setRequestId(requestId);
        order.setChatId(456L);
        order.setStatus(OrderStatus.SENT.name());

        StoredFile storedFile = new StoredFile();
        storedFile.setMaxToken("uploaded-token");

        OrderRequestService orders = mock(OrderRequestService.class);
        MaxFileUploadService upload = mock(MaxFileUploadService.class);
        MessageSender sender = mock(MessageSender.class);
        when(orders.findByRequestId(requestId)).thenReturn(order);
        when(orders.saveResultFile(eq(order), eq("order_result.zip"), any())).thenReturn(storedFile);
        when(orders.claimResultProcessing(requestId)).thenReturn(true);
        when(orders.claimNotification(requestId)).thenReturn(true);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("order-result.xlsx"));
            zip.write(new byte[]{1, 2});
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("order_result.json"));
            zip.write("{\"notFoundItems\":[],\"notAvailableItems\":[]}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }

        MessageProperties properties = new MessageProperties();
        properties.setCorrelationId(requestId.toString());
        properties.setContentType("application/zip");
        properties.setHeader("contractVersion", "1");
        properties.setHeader("requestId", requestId.toString());
        properties.setHeader("messageType", "ORDER_RESULT");
        properties.setHeader("fileSize", (long) bytes.size());
        Message message = new Message(bytes.toByteArray(), properties);

        new OrderResultProcessor(new ObjectMapper(), orders, upload, sender).process(message);

        verify(sender).sendFile(contains("Заказ обработан 1С"), eq("uploaded-token"), eq(456L));
        verify(orders).markResultProcessed(requestId, OrderStatus.COMPLETED);
        verifyNoInteractions(upload);
    }

    @Test
    void repeatedDeliveryDoesNotNotifyTwice() throws Exception {
        UUID requestId = UUID.randomUUID();
        BotOrder order = new BotOrder();
        order.setRequestId(requestId);
        order.setChatId(456L);
        order.setStatus(OrderStatus.SENT.name());

        StoredFile storedFile = new StoredFile();
        storedFile.setMaxToken("uploaded-token");

        OrderRequestService orders = mock(OrderRequestService.class);
        MaxFileUploadService upload = mock(MaxFileUploadService.class);
        MessageSender sender = mock(MessageSender.class);

        when(orders.findByRequestId(requestId)).thenReturn(order);
        when(orders.saveResultFile(eq(order), eq("order_result.zip"), any())).thenReturn(storedFile);
        when(orders.claimResultProcessing(requestId)).thenReturn(true);

        // Уведомление уже отправлялось — claim должен отказать.
        when(orders.claimNotification(requestId)).thenReturn(false);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("order-result.xlsx"));
            zip.write(new byte[]{1, 2});
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("order_result.json"));
            zip.write("{\"notFoundItems\":[],\"notAvailableItems\":[]}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }

        MessageProperties properties = new MessageProperties();
        properties.setCorrelationId(requestId.toString());
        properties.setContentType("application/zip");
        properties.setHeader("contractVersion", "1");
        properties.setHeader("requestId", requestId.toString());
        properties.setHeader("messageType", "ORDER_RESULT");
        properties.setHeader("fileSize", (long) bytes.size());
        Message message = new Message(bytes.toByteArray(), properties);

        new OrderResultProcessor(new ObjectMapper(), orders, upload, sender).process(message);

        verify(orders).claimResultProcessing(requestId);
        verify(orders).claimNotification(requestId);
        verify(sender, never()).sendFile(any(), any(), any());
        verifyNoInteractions(upload);
    }

    @Test
    void duplicateCustomerIsIgnoredWhenAlreadyProcessed() {
        UUID requestId = UUID.randomUUID();
        BotOrder order = new BotOrder();
        order.setRequestId(requestId);
        order.setChatId(456L);
        order.setStatus(OrderStatus.SENT.name());

        OrderRequestService orders = mock(OrderRequestService.class);
        MaxFileUploadService upload = mock(MaxFileUploadService.class);
        MessageSender sender = mock(MessageSender.class);

        when(orders.findByRequestId(requestId)).thenReturn(order);
        // Другая реплика приложения уже забрала этот результат в работу.
        when(orders.claimResultProcessing(requestId)).thenReturn(false);

        MessageProperties properties = new MessageProperties();
        properties.setCorrelationId(requestId.toString());
        properties.setContentType("application/json");
        properties.setHeader("contractVersion", "1");
        properties.setHeader("requestId", requestId.toString());
        properties.setHeader("messageType", "ORDER_ERROR");
        properties.setHeader("fileSize", (long) 0);
        Message message = new Message(
                "{\"requestId\":\"".concat(requestId.toString())
                        .concat("\",\"errorCode\":\"E\",\"message\":\"m\",\"retryable\":false}")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8),
                properties
        );

        new OrderResultProcessor(new ObjectMapper(), orders, upload, sender).process(message);

        verifyNoInteractions(sender);
        verify(orders, never()).markFinalOneCFailure(any(), any());
    }

    @Test
    void retryableErrorIsRescheduledWithoutNotifyingUser() {
        UUID requestId = UUID.randomUUID();
        BotOrder order = new BotOrder();
        order.setRequestId(requestId);
        order.setChatId(456L);
        order.setStatus(OrderStatus.SENT.name());

        OrderRequestService orders = mock(OrderRequestService.class);
        MaxFileUploadService upload = mock(MaxFileUploadService.class);
        MessageSender sender = mock(MessageSender.class);

        when(orders.findByRequestId(requestId)).thenReturn(order);
        when(orders.claimResultProcessing(requestId)).thenReturn(true);

        Message message = errorMessage(
                requestId,
                "{\"requestId\":\"" + requestId
                        + "\",\"errorCode\":\"1C_BUSY\",\"message\":\"Занято\",\"retryable\":true}"
        );

        new OrderResultProcessor(new ObjectMapper(), orders, upload, sender).process(message);

        verify(orders).scheduleOneCRetry(requestId);
        verify(orders, never()).markFinalOneCFailure(any(), any());
        verify(orders, never()).claimNotification(any());
        verifyNoInteractions(sender, upload);
    }

    @Test
    void finalErrorNotifiesUserOnceAndClosesOrder() throws Exception {
        UUID requestId = UUID.randomUUID();
        BotOrder order = new BotOrder();
        order.setRequestId(requestId);
        order.setChatId(456L);
        order.setStatus(OrderStatus.SENT.name());

        OrderRequestService orders = mock(OrderRequestService.class);
        MaxFileUploadService upload = mock(MaxFileUploadService.class);
        MessageSender sender = mock(MessageSender.class);

        when(orders.findByRequestId(requestId)).thenReturn(order);
        when(orders.claimResultProcessing(requestId)).thenReturn(true);
        when(orders.claimNotification(requestId)).thenReturn(true);

        Message message = errorMessage(
                requestId,
                "{\"requestId\":\"" + requestId
                        + "\",\"errorCode\":\"BAD_FILE\",\"message\":\"Файл поврежден\",\"retryable\":false}"
        );

        new OrderResultProcessor(new ObjectMapper(), orders, upload, sender).process(message);

        verify(orders).markFinalOneCFailure(requestId, "BAD_FILE");
        verify(sender).sendMessage(contains("Файл поврежден"), eq(456L));
        verify(orders).markResultProcessed(requestId, OrderStatus.FAILED);
        verifyNoInteractions(upload);
    }

    @Test
    void errorWithForeignRequestIdIsRejected() {
        UUID requestId = UUID.randomUUID();
        BotOrder order = new BotOrder();
        order.setRequestId(requestId);
        order.setChatId(456L);
        order.setStatus(OrderStatus.SENT.name());

        OrderRequestService orders = mock(OrderRequestService.class);
        MaxFileUploadService upload = mock(MaxFileUploadService.class);
        MessageSender sender = mock(MessageSender.class);

        when(orders.findByRequestId(requestId)).thenReturn(order);
        when(orders.claimResultProcessing(requestId)).thenReturn(true);

        Message message = errorMessage(
                requestId,
                "{\"requestId\":\"" + UUID.randomUUID()
                        + "\",\"errorCode\":\"X\",\"message\":\"m\",\"retryable\":false}"
        );

        OrderResultProcessor processor =
                new OrderResultProcessor(new ObjectMapper(), orders, upload, sender);

        assertThrows(IllegalArgumentException.class, () -> processor.process(message));
        verify(orders, never()).markFinalOneCFailure(any(), any());
        verifyNoInteractions(sender, upload);
    }

    private static Message errorMessage(UUID requestId, String json) {
        MessageProperties properties = new MessageProperties();
        properties.setCorrelationId(requestId.toString());
        properties.setContentType("application/json");
        properties.setHeader("contractVersion", "1");
        properties.setHeader("requestId", requestId.toString());
        properties.setHeader("messageType", "ORDER_ERROR");
        properties.setHeader("fileSize", (long) json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        return new Message(json.getBytes(java.nio.charset.StandardCharsets.UTF_8), properties);
    }
}
