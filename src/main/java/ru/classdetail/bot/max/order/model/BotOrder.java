package ru.classdetail.bot.max.order.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import ru.classdetail.bot.model.BotUser;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "bot_order")
public class BotOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private BotUser user;

    @Column(name = "source", nullable = false, length = 20)
    private String source;

    @Column(name = "status", nullable = false, length = 30)
    private String status;

    @Column(name = "request_id", nullable = false, unique = true)
    private UUID requestId;

    @Column(name = "chat_id")
    private Long chatId;

    @Column(name = "one_c_document_id", length = 36)
    private String oneCDocumentId;

    @Column(name = "one_c_document_num", length = 20)
    private String oneCDocumentNum;

    @Column(name = "one_c_document_type", length = 50)
    private String oneCDocumentType;

    @Column(name = "one_c_document_date")
    private LocalDate oneCDocumentDate;

    @Column(name = "item_count")
    private Integer itemCount;

    @Column(name = "fail_reason", length = 64)
    private String failReason;

    @Column(name = "max_invoice_mid", length = 64)
    private String maxInvoiceMid;

    @Column(name = "max_file_token", length = 255)
    private String maxFileToken;

    @Column(name = "publish_attempts", nullable = false)
    private Integer publishAttempts = 0;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    /**
     * Момент отправки заказа в 1С. От него отсчитывается окно ожидания
     * результата (timeout), чтобы обнаружить заказ, по которому 1С молчит.
     */
    @Column(name = "sent_at")
    private Instant sentAt;

    /**
     * Время окончательной обработки ответа 1С (успех или окончательная ошибка).
     * Используется для идемпотентности: повторно доставленный результат
     * не должен порождать повторное уведомление пользователя.
     */
    @Column(name = "result_processed_at")
    private Instant resultProcessedAt;

    /**
     * Признак того, что пользователь уже получил итоговое уведомление
     * (файл-результат или текст ошибки). Защищает от дублей при
     * повторной доставке сообщения из RabbitMQ.
     */
    @Column(name = "notified_at")
    private Instant notifiedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    void onUpdate() { updatedAt = Instant.now(); }

}
