package ru.classdetail.bot;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import ru.classdetail.bot.client.model.FileAttachment;
import ru.classdetail.bot.max.order.data.OrderMessageRequest;
import ru.classdetail.bot.max.order.handler.OrderFileHandler;
import ru.classdetail.bot.max.order.model.BotOrder;
import ru.classdetail.bot.max.order.model.OrderStatus;
import ru.classdetail.bot.max.order.service.MaxFileDownloadService;
import ru.classdetail.bot.max.order.service.OrderRequestService;
import ru.classdetail.bot.max.product.OrderMessageProducer;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Приём Excel от пользователя: скачивание файла, создание заказа
 * и публикация в RabbitMQ. Отдельное внимание — идемпотентности:
 * повторная обработка того же сообщения MAX не должна создавать
 * второй заказ.
 */
class OrderFileHandlerTest {

    private static final String XLSX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String XLS_CONTENT_TYPE = "application/vnd.ms-excel";

    private final MaxFileDownloadService downloader = mock(MaxFileDownloadService.class);
    private final OrderMessageProducer producer = mock(OrderMessageProducer.class);
    private final OrderRequestService orders = mock(OrderRequestService.class);
    private final OrderFileHandler handler = new OrderFileHandler(downloader, producer, orders);

    private static FileAttachment xlsx(String name, long size) {
        return new FileAttachment().filename(name).size(size);
    }

    /** Заказ отсутствует в базе — обычный первый приём файла. */
    private void noExistingOrder() {
        when(orders.findByRequestId(any()))
                .thenThrow(new IllegalArgumentException("not found"));
    }

    @Test
    void downloadsPersistsAndPublishesExcel() {
        byte[] bytes = {1, 2, 3};
        when(downloader.download(any())).thenReturn(bytes);
        noExistingOrder();
        when(orders.createOrder(any(), anyLong(), anyLong(), anyString(), anyString(), any()))
                .thenReturn(new BotOrder());

        FileAttachment attachment = xlsx("items.xlsx", 3L);

        UUID requestId = handler.handle(attachment, 123L, 456L, "max-message-1");

        assertNotNull(requestId);
        verify(downloader).download(attachment);
        verify(orders).createOrder(eq(requestId), eq(123L), eq(456L), eq("items.xlsx"),
                eq(XLSX_CONTENT_TYPE), eq(bytes));
        verify(orders).registerPublishAttempt(requestId);
        verify(orders).markPublishSuccess(requestId);
        verify(producer).send(any(OrderMessageRequest.class), eq(bytes));
    }

    @Test
    void publishesOrderRequestWithContractFields() {
        byte[] bytes = {10, 20, 30, 40};
        when(downloader.download(any())).thenReturn(bytes);
        noExistingOrder();
        when(orders.createOrder(any(), anyLong(), anyLong(), anyString(), anyString(), any()))
                .thenReturn(new BotOrder());

        UUID requestId = handler.handle(xlsx("zakaz.xlsx", 4L), 111L, 222L, "mid-7");

        ArgumentCaptor<OrderMessageRequest> captor =
                ArgumentCaptor.forClass(OrderMessageRequest.class);
        verify(producer).send(captor.capture(), eq(bytes));

        OrderMessageRequest sent = captor.getValue();
        assertEquals(requestId, sent.requestId());
        assertEquals(111L, sent.maxUserId());
        assertEquals(222L, sent.chatId());
        assertEquals("zakaz.xlsx", sent.filename());
        assertEquals(XLSX_CONTENT_TYPE, sent.contentType());
        assertEquals(4L, sent.fileSize());
    }

    @Test
    void acceptsLegacyXlsExtension() {
        byte[] bytes = {1, 2};
        when(downloader.download(any())).thenReturn(bytes);
        noExistingOrder();
        when(orders.createOrder(any(), anyLong(), anyLong(), anyString(), anyString(), any()))
                .thenReturn(new BotOrder());

        handler.handle(xlsx("items.XLS", 2L), 123L, 456L, "max-message-xls");

        verify(orders).createOrder(any(), anyLong(), anyLong(), eq("items.XLS"),
                eq(XLS_CONTENT_TYPE), eq(bytes));
    }

    @Test
    void rejectsUnsupportedExtensionBeforeDownload() {
        FileAttachment attachment = xlsx("items.csv", 20L);

        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(attachment, 123L, 456L, "max-message-2"));
        verifyNoInteractions(downloader, producer, orders);
    }

    @Test
    void rejectsMissingFilename() {
        FileAttachment attachment = new FileAttachment().size(20L);

        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(attachment, 123L, 456L, "mid-blank-name"));
        verifyNoInteractions(downloader, producer, orders);
    }

    @Test
    void rejectsTooLongFilename() {
        String longName = "a".repeat(101) + ".xlsx";

        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(xlsx(longName, 20L), 123L, 456L, "mid-long-name"));
        verifyNoInteractions(downloader, producer, orders);
    }

    @Test
    void rejectsNonPositiveSize() {
        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(xlsx("items.xlsx", 0L), 123L, 456L, "mid-zero-size"));
        verifyNoInteractions(downloader, producer, orders);
    }

    @Test
    void rejectsMissingUserOrChat() {
        FileAttachment attachment = xlsx("items.xlsx", 3L);

        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(attachment, null, 456L, "mid-no-user"));
        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(attachment, 123L, null, "mid-no-chat"));
        verifyNoInteractions(downloader, producer, orders);
    }

    @Test
    void rejectsMissingMaxMessageId() {
        FileAttachment attachment = xlsx("items.xlsx", 3L);

        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(attachment, 123L, 456L, "  "));
        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(attachment, 123L, 456L, null));
        verifyNoInteractions(downloader, producer, orders);
    }

    @Test
    void rejectsDownloadedSizeMismatch() {
        when(downloader.download(any())).thenReturn(new byte[]{1, 2});

        FileAttachment attachment = xlsx("items.xlsx", 5L);

        assertThrows(IllegalStateException.class,
                () -> handler.handle(attachment, 123L, 456L, "mid-size-mismatch"));
        verifyNoInteractions(producer);
        verify(orders, never())
                .createOrder(any(), anyLong(), anyLong(), anyString(), anyString(), any());
    }

    @Test
    void requestIdIsStableForSameTriple() {
        byte[] bytes = {1, 2, 3};
        when(downloader.download(any())).thenReturn(bytes);
        noExistingOrder();
        when(orders.createOrder(any(), anyLong(), anyLong(), anyString(), anyString(), any()))
                .thenReturn(new BotOrder());

        UUID first = handler.handle(xlsx("items.xlsx", 3L), 123L, 456L, "mid-stable");
        UUID second = handler.handle(xlsx("items.xlsx", 3L), 123L, 456L, "mid-stable");

        assertEquals(first, second,
                "Повторная обработка того же сообщения MAX не должна менять requestId");
    }

    @Test
    void requestIdDiffersByChatUserAndMid() {
        byte[] bytes = {1, 2, 3};
        when(downloader.download(any())).thenReturn(bytes);
        noExistingOrder();
        when(orders.createOrder(any(), anyLong(), anyLong(), anyString(), anyString(), any()))
                .thenReturn(new BotOrder());

        UUID base = handler.handle(xlsx("items.xlsx", 3L), 123L, 456L, "mid-1");
        UUID otherChat = handler.handle(xlsx("items.xlsx", 3L), 123L, 999L, "mid-1");
        UUID otherUser = handler.handle(xlsx("items.xlsx", 3L), 777L, 456L, "mid-1");
        UUID otherMid = handler.handle(xlsx("items.xlsx", 3L), 123L, 456L, "mid-2");

        assertNotEquals(base, otherChat, "chatId обязан входить в ключ идемпотентности");
        assertNotEquals(base, otherUser, "maxUserId обязан входить в ключ идемпотентности");
        assertNotEquals(base, otherMid, "mid обязан входить в ключ идемпотентности");
    }

    @Test
    void doesNotRepublishWhenExistingOrderAlreadySent() {
        byte[] bytes = {1, 2, 3};
        when(downloader.download(any())).thenReturn(bytes);

        BotOrder existing = new BotOrder();
        existing.setStatus(OrderStatus.SENT.name());
        when(orders.findByRequestId(any())).thenReturn(existing);

        UUID requestId = handler.handle(xlsx("items.xlsx", 3L), 123L, 456L, "mid-sent");

        assertNotNull(requestId);
        verify(orders, never())
                .createOrder(any(), anyLong(), anyLong(), anyString(), anyString(), any());
        verifyNoInteractions(producer);
    }

    @Test
    void republishesWhenPublishPreviouslyFailed() {
        byte[] bytes = {1, 2, 3};
        when(downloader.download(any())).thenReturn(bytes);

        BotOrder existing = new BotOrder();
        existing.setStatus(OrderStatus.FAILED.name());
        existing.setFailReason("RABBIT_PUBLISH_FAILED");
        when(orders.findByRequestId(any())).thenReturn(existing);

        handler.handle(xlsx("items.xlsx", 3L), 123L, 456L, "mid-failed");

        verify(orders, never())
                .createOrder(any(), anyLong(), anyLong(), anyString(), anyString(), any());
        verify(producer).send(any(OrderMessageRequest.class), eq(bytes));
        verify(orders).markPublishSuccess(any());
    }

    @Test
    void marksPublishFailureAndRethrowsWhenBrokerRejectsOrder() {
        byte[] bytes = {1, 2, 3};
        when(downloader.download(any())).thenReturn(bytes);
        noExistingOrder();
        when(orders.createOrder(any(), anyLong(), anyLong(), anyString(), anyString(), any()))
                .thenReturn(new BotOrder());

        doThrow(new IllegalStateException("RabbitMQ недоступен"))
                .when(producer).send(any(OrderMessageRequest.class), any());

        assertThrows(IllegalStateException.class,
                () -> handler.handle(xlsx("items.xlsx", 3L), 123L, 456L, "mid-broker-down"));

        verify(orders).markPublishFailure(any());
        verify(orders).updateStatus(any(), eq(OrderStatus.FAILED), eq("RABBIT_PUBLISH_FAILED"));
    }
}