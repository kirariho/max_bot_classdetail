package ru.classdetail.bot.max.order.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.classdetail.bot.max.order.data.OrderFilePayload;
import ru.classdetail.bot.max.order.data.OrderMessageRequest;
import ru.classdetail.bot.max.order.model.BotFile;
import ru.classdetail.bot.max.order.model.BotOrder;
import ru.classdetail.bot.max.order.model.OrderStatus;
import ru.classdetail.bot.max.order.model.StoredFile;
import ru.classdetail.bot.max.order.repository.BotFileRepository;
import ru.classdetail.bot.max.order.repository.BotOrderRepository;
import ru.classdetail.bot.max.order.repository.StoredFileRepository;
import ru.classdetail.bot.model.BotUser;
import ru.classdetail.bot.repository.BotUserRepository;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Slf4j
@Service
public class OrderRequestService {

    private static final int MAX_PUBLISH_ATTEMPTS = 5;
    private static final long INITIAL_RETRY_DELAY_SECONDS = 60;
    private static final long MAX_RETRY_DELAY_SECONDS = 1800;

    public static final String RABBIT_PUBLISH_FAILED = "RABBIT_PUBLISH_FAILED";
    public static final String RABBIT_PUBLISH_EXHAUSTED = "RABBIT_PUBLISH_EXHAUSTED";
    public static final String ONE_C_RETRYABLE = "ONE_C_RETRYABLE";
    public static final String ONE_C_RETRY_EXHAUSTED = "ONE_C_RETRY_EXHAUSTED";
    public static final String ONE_C_ERROR = "ONE_C_ERROR";
    public static final String ONE_C_RESPONSE_TIMEOUT = "ONE_C_RESPONSE_TIMEOUT";
    public static final String ONE_C_RESPONSE_TIMEOUT_EXHAUSTED = "ONE_C_TIMEOUT_EXHAUSTED";

    private final BotUserRepository botUserRepository;
    private final BotOrderRepository botOrderRepository;
    private final StoredFileRepository storedFileRepository;
    private final BotFileRepository botFileRepository;

    public OrderRequestService(
            BotUserRepository botUserRepository,
            BotOrderRepository botOrderRepository,
            StoredFileRepository storedFileRepository,
            BotFileRepository botFileRepository){
        this.botFileRepository = botFileRepository;
        this.botOrderRepository = botOrderRepository;
        this.botUserRepository = botUserRepository;
        this.storedFileRepository = storedFileRepository;
    }


    @Transactional
    public BotOrder createOrder(UUID requestId, Long maxUserId,Long chatId, String filename, String contentType, byte[] bytes){
        BotUser botUser = botUserRepository.findByMaxUserId(maxUserId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь MAX не найден."));
        Instant expiresAt = Instant.now().plus(30, ChronoUnit.DAYS);

        BotOrder order = new BotOrder();
        order.setUser(botUser);
        order.setSource("MAX");
        order.setStatus(OrderStatus.PENDING.name());
        order.setRequestId(requestId);
        order.setChatId(chatId);

        order = botOrderRepository.save(order);

        StoredFile storedFile = new StoredFile();
        storedFile.setUser(botUser);
        storedFile.setOrder(order);
        storedFile.setDirection("IN");
        storedFile.setKind("ORDER_SOURCE");
        storedFile.setOriginalName(filename);
        storedFile.setContentType(contentType);
        storedFile.setSizeBytes(bytes.length);
        storedFile.setStorage("DB");
        storedFile.setStoragePath("bot_files");
        storedFile.setExpiresAt(expiresAt);
        storedFile.setChecksumSha256(sha256(bytes));

        storedFile = storedFileRepository.save(storedFile);

        BotFile botFile = new BotFile();
        botFile.setMaxUserId(botUser.getMaxUserId());
        botFile.setStoredFile(storedFile);
        botFile.setFileName(filename);
        botFile.setContentType(contentType);
        botFile.setFileData(bytes);
        botFile.setExpiresAt(expiresAt);

        botFileRepository.save(botFile);

        return order;
    }

    @Transactional
    public void updateStatus(UUID requestId, OrderStatus status, String reason){
        BotOrder order = botOrderRepository.findByRequestId(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Не удалось найти заказ " + requestId));
        order.setStatus(status.name());
        order.setFailReason(reason == null ? null : reason.substring(0, Math.min(64, reason.length())));
    }
    @Transactional
    public OrderFilePayload loadSourcePayload(BotOrder order){
        BotOrder manageOrder = botOrderRepository.findByRequestId(order.getRequestId())
                .orElseThrow(() -> new IllegalArgumentException("Не удалось найти заказ."));
        StoredFile storedFile = storedFileRepository.findFirstByOrderIdAndKind(manageOrder.getId(), "ORDER_SOURCE")
                .orElseThrow(() -> new IllegalArgumentException("Не удалось найти исходный файл заказа"));
        BotFile file = botFileRepository.findByStoredFileId(storedFile.getId())
                .orElseThrow(() -> new IllegalArgumentException("Не удалось найти бинарное содержимое исходного файла"));
        OrderMessageRequest request = new OrderMessageRequest(
                manageOrder.getRequestId(), manageOrder.getUser().getMaxUserId(), manageOrder.getChatId(),
                storedFile.getOriginalName(), storedFile.getContentType(), storedFile.getSizeBytes());
        return new OrderFilePayload(request, file.getFileData());

    }

    @Transactional(readOnly = true)
    public BotOrder findByRequestId(UUID requestId){
        return botOrderRepository.findByRequestId(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Не удалось найти заказ " + requestId));
    }

    @Transactional
    public StoredFile saveResultFile(BotOrder order, String filename, byte[] bytes){
        Instant expiresAt = Instant.now().plus(30, ChronoUnit.DAYS);
        StoredFile storedFile = storedFileRepository.findFirstByOrderIdAndKind(order.getId(), "ORDER_RESULT")
                .orElseGet(() -> {
                    StoredFile created = new StoredFile();
                    created.setUser(order.getUser());
                    created.setOrder(order);
                    created.setDirection("OUT");
                    created.setKind("ORDER_RESULT");
                    created.setOriginalName(filename);
                    created.setContentType("application/zip");
                    created.setStorage("DB");
                    created.setStoragePath("bot_files");
                    return storedFileRepository.save(created);
                });

        storedFile.setOriginalName(filename);
        storedFile.setContentType("application/zip");
        storedFile.setSizeBytes(bytes.length);
        storedFile.setExpiresAt(expiresAt);
        storedFile.setChecksumSha256(sha256(bytes));

        storedFile = storedFileRepository.save(storedFile);

        BotFile botFile = botFileRepository.findByStoredFileId(storedFile.getId()).orElseGet(BotFile::new);
        botFile.setMaxUserId(order.getUser().getMaxUserId());
        botFile.setStoredFile(storedFile);
        botFile.setFileName(filename);
        botFile.setContentType("application/zip");
        botFile.setFileData(bytes);
        botFile.setExpiresAt(expiresAt);

        botFileRepository.save(botFile);

        return storedFile;
    }

    @Transactional(readOnly = true)
    public List<BotOrder> findOrdersForRepublish() {
        return botOrderRepository.findDueForRepublish(
                OrderStatus.PENDING.name(),
                OrderStatus.FAILED.name(),
                List.of(RABBIT_PUBLISH_FAILED, ONE_C_RETRYABLE),
                Instant.now(),
                PageRequest.of(0, 20)
        );
    }

    @Transactional
    public void saveMaxFileToken(Long storedFileId, UUID requestId, String token){
        StoredFile storedFile = storedFileRepository.findById(storedFileId)
                .orElseThrow(() -> new IllegalArgumentException("Запись файла не найдена"));
        storedFile.setMaxToken(token);
        BotOrder order = botOrderRepository.findByRequestId(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Не удается найти заказ " + requestId));
        order.setMaxFileToken(token);
    }

    private String sha256(byte[] bytes) {
        try{
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return HexFormat.of().formatHex(digest);
        }catch(NoSuchAlgorithmException e){
            throw new IllegalStateException("SHA-256  недоступен в JVM.", e);
        }
    }

    @Transactional
    public void registerPublishAttempt(UUID requestId) {
        BotOrder order = findOrderForUpdate(requestId);

        if (order.getPublishAttempts() >= MAX_PUBLISH_ATTEMPTS) {
            throw new IllegalStateException(
                    "Исчерпано максимальное количество попыток публикации заказа."
            );
        }

        order.setPublishAttempts(order.getPublishAttempts() + 1);
        order.setNextRetryAt(null);
    }

    @Transactional
    public void markPublishSuccess(UUID requestId) {
        BotOrder order = findOrderForUpdate(requestId);

        order.setStatus(OrderStatus.SENT.name());
        order.setFailReason(null);
        order.setNextRetryAt(null);
        order.setSentAt(Instant.now());
    }

    @Transactional
    public void markPublishFailure(UUID requestId) {
        BotOrder order = findOrderForUpdate(requestId);

        if (order.getPublishAttempts() >= MAX_PUBLISH_ATTEMPTS) {
            order.setStatus(OrderStatus.FAILED.name());
            order.setFailReason(RABBIT_PUBLISH_EXHAUSTED);
            order.setNextRetryAt(null);
            return;
        }

        order.setStatus(OrderStatus.FAILED.name());
        order.setFailReason(RABBIT_PUBLISH_FAILED);
        order.setNextRetryAt(calculateNextRetryAt(order.getPublishAttempts()));
    }

    @Transactional
    public void scheduleOneCRetry(UUID requestId) {
        BotOrder order = findOrderForUpdate(requestId);

        if (order.getPublishAttempts() >= MAX_PUBLISH_ATTEMPTS) {
            order.setStatus(OrderStatus.FAILED.name());
            order.setFailReason(ONE_C_RETRY_EXHAUSTED);
            order.setNextRetryAt(null);
            return;
        }

        order.setStatus(OrderStatus.FAILED.name());
        order.setFailReason(ONE_C_RETRYABLE);
        order.setNextRetryAt(calculateNextRetryAt(order.getPublishAttempts()));
    }

    @Transactional
    public void markFinalOneCFailure(UUID requestId, String reason) {
        BotOrder order = findOrderForUpdate(requestId);

        order.setStatus(OrderStatus.FAILED.name());
        order.setFailReason(
                reason == null
                        ? ONE_C_ERROR
                        : reason.substring(0, Math.min(64, reason.length()))
        );
        order.setNextRetryAt(null);
    }

    private Instant calculateNextRetryAt(int attempts) {
        long multiplier = 1L << Math.min(attempts - 1, 10);
        long delay = Math.min(
                INITIAL_RETRY_DELAY_SECONDS * multiplier,
                MAX_RETRY_DELAY_SECONDS
        );

        return Instant.now().plusSeconds(delay);
    }

    private BotOrder findOrderForUpdate(UUID requestId) {
        return botOrderRepository.findByRequestIdForUpdate(requestId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Не удалось найти заказ " + requestId
                ));
    }

    /**
     * Блокирует заказ на время обработки ответа 1С и проверяет,
     * не был ли результат уже окончательно обработан.
     * Защищает от дублей при повторной доставке одного и того же
     * сообщения RabbitMQ разными экземплярами приложения.
     *
     * @return true, если результат ещё не обработан и его нужно обработать
     */
    @Transactional
    public boolean claimResultProcessing(UUID requestId) {
        BotOrder order = findOrderForUpdate(requestId);

        if (order.getResultProcessedAt() != null) {
            log.info(
                    "Результат заказа уже окончательно обработан. requestId={}",
                    requestId
            );
            return false;
        }

        return true;
    }

    /**
     * Проверяет, отправлено ли уже итоговое уведомление по заказу.
     * Состояние не изменяет — только читает.
     *
     * Используется перед отправкой файла в MAX, чтобы не слать
     * повторно то, что уже успешно отправлено.
     */
    @Transactional(readOnly = true)
    public boolean isNotified(UUID requestId) {
        BotOrder order = findOrderForUpdate(requestId);

        return order.getNotifiedAt() != null;
    }

    /**
     * Помечает, что пользователю отправлено итоговое уведомление
     * по заказу.
     *
     * Вызывается ТОЛЬКО после успешной отправки файла в MAX.
     * Если отправка упала, отметка не ставится, и повторная
     * обработка сообщения отправит заказ заново (подход at-least-once:
     * гарантируем доставку, допуская редкий повтор при сбое между
     * отправкой и фиксацией отметки).
     */
    @Transactional
    public void markNotified(UUID requestId) {
        BotOrder order = findOrderForUpdate(requestId);

        order.setNotifiedAt(Instant.now());
    }

    /**
     * Открывает окно ожидания ответа 1С заново при повторной публикации.
     */
    @Transactional
    public void reopenAwaitingWindow(UUID requestId) {
        BotOrder order = findOrderForUpdate(requestId);

        order.setStatus(OrderStatus.SENT.name());
        order.setFailReason(null);
        order.setNextRetryAt(null);
        order.setSentAt(Instant.now());
    }

    @Transactional
    public void markAwaitingTimeout(UUID requestId) {
        BotOrder order = findOrderForUpdate(requestId);

        if (order.getResultProcessedAt() != null) {
            return;
        }

        order.setStatus(OrderStatus.AWAITING_TIMEOUT.name());
        order.setSentAt(null);
        order.setNextRetryAt(null);
    }

    @Transactional
    public void markResultProcessed(UUID requestId, OrderStatus status) {
        BotOrder order = findOrderForUpdate(requestId);

        order.setStatus(status.name());
        order.setResultProcessedAt(Instant.now());
        order.setSentAt(null);
        order.setNextRetryAt(null);
    }

    @Transactional(readOnly = true)
    public List<BotOrder> findOrdersAwaitingResult(Instant sentBefore, int limit) {
        return botOrderRepository.findAwaitingResult(
                List.of(OrderStatus.SENT.name(), OrderStatus.PROCESSING.name()),
                sentBefore,
                PageRequest.of(0, limit)
        );
    }

    @Transactional(readOnly = true)
    public List<BotOrder> findAwaitingTimeoutOrders(int limit) {
        return botOrderRepository.findByStatusAndPublishAttemptsLessThanOrderByCreatedAtAsc(
                OrderStatus.AWAITING_TIMEOUT.name(),
                MAX_PUBLISH_ATTEMPTS,
                PageRequest.of(0, limit)
        );
    }

    /**
     * Заказы, у которых попытки исчерпаны и результат так и не получен.
     */
    @Transactional(readOnly = true)
    public List<BotOrder> findAbandonedAwaitingOrders(int limit) {
        return botOrderRepository.findAbandonedAwaiting(
                OrderStatus.AWAITING_TIMEOUT.name(),
                MAX_PUBLISH_ATTEMPTS,
                PageRequest.of(0, limit)
        );
    }

    @Transactional
    public void failAwaitingTimeoutExhausted(UUID requestId) {
        BotOrder order = findOrderForUpdate(requestId);

        if (order.getResultProcessedAt() != null) {
            return;
        }

        order.setStatus(OrderStatus.FAILED.name());
        order.setFailReason(ONE_C_RESPONSE_TIMEOUT_EXHAUSTED);
        order.setResultProcessedAt(Instant.now());
        order.setSentAt(null);
        order.setNextRetryAt(null);
    }

    @Transactional
    public int deleteExpiredFiles(Instant now, int limit) {
        List<StoredFile> expiredFiles =
                storedFileRepository.findExpired(now, PageRequest.of(0, limit));

        if (expiredFiles.isEmpty()) {
            return 0;
        }

        for (StoredFile storedFile : expiredFiles) {
            botFileRepository.deleteByStoredFileId(storedFile.getId());
            storedFileRepository.delete(storedFile);
        }

        return expiredFiles.size();
    }



}
