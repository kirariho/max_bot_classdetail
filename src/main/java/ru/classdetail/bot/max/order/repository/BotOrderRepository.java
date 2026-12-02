package ru.classdetail.bot.max.order.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.classdetail.bot.max.order.model.BotOrder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BotOrderRepository extends JpaRepository<BotOrder, Long> {
    @EntityGraph(attributePaths = "user")
    Optional<BotOrder> findByRequestId(UUID requestId);

    @EntityGraph(attributePaths = "user")
    List<BotOrder> findTop20ByStatusOrderByCreatedAtAsc(String status);

    @EntityGraph(attributePaths = "user")
    List<BotOrder> findTop20ByStatusAndFailReasonOrderByCreatedAtAsc(String status, String failReason);

    @Query("""
    select o from BotOrder o
    where
        (
            o.status = :pending
            and (
                o.nextRetryAt is null
                or o.nextRetryAt <= :now
            )
        )
        or
        (
            o.status = :failed
            and o.failReason in :retryableReasons
            and o.nextRetryAt is not null
            and o.nextRetryAt <= :now
        )
    order by coalesce(o.nextRetryAt, o.createdAt) asc
    """)
    @EntityGraph(attributePaths = "user")
    List<BotOrder> findDueForRepublish(
            @Param("pending") String pending,
            @Param("failed") String failed,
            @Param("retryableReasons") List<String> retryableReasons,
            @Param("now") Instant now,
            Pageable pageable
    );

    /**
     * Заказы, ушедшие в 1С, но не получившие ответ за окно ожидания.
     * Ограничение sent_at <= :sentBefore отсекает только что отправленные.
     */
    @Query("""
    select o from BotOrder o
    where
        o.status in :statuses
        and o.resultProcessedAt is null
        and o.sentAt is not null
        and o.sentAt <= :sentBefore
    order by o.sentAt asc
    """)
    @EntityGraph(attributePaths = "user")
    List<BotOrder> findAwaitingResult(
            @Param("statuses") List<String> statuses,
            @Param("sentBefore") Instant sentBefore,
            Pageable pageable
    );

    @EntityGraph(attributePaths = "user")
    List<BotOrder> findByStatusAndPublishAttemptsLessThanOrderByCreatedAtAsc(
            String status,
            int publishAttempts,
            Pageable pageable
    );

    /**
     * Заказы, по которым 1С так и не ответила и попытки исчерпаны.
     */
    @Query("""
    select o from BotOrder o
    where
        o.status = :status
        and o.resultProcessedAt is null
        and o.publishAttempts >= :maxAttempts
    order by o.createdAt asc
    """)
    @EntityGraph(attributePaths = "user")
    List<BotOrder> findAbandonedAwaiting(
            @Param("status") String status,
            @Param("maxAttempts") int maxAttempts,
            Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from BotOrder o where o.requestId = :requestId")
    Optional<BotOrder> findByRequestIdForUpdate(
            @Param("requestId") UUID requestId
    );
}
