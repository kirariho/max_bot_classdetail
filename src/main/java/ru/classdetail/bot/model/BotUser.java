package ru.classdetail.bot.model;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import ru.classdetail.bot.model.data.DialogStep;

import java.time.Instant;

@Entity
@Table(name = "bot_user")
@Getter
@Setter
@NoArgsConstructor

public class BotUser {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "chat_id")
    private Long chatId;

    @Column(name = "max_user_id", unique = true, nullable = false)
    private Long maxUserId;

    @Column(name = "max_name")
    private String maxName;

    @Column(length = 20)
    private String phone;

    @Column(name = "phone_verified")
    private boolean phoneVerified;

    @Column(name = "registration_code_used", length = 6)
    private String registrationCode;

    @Column(length = 50)
    private String status;

    @Enumerated(EnumType.STRING)
    @Column(name = "dialog_step", length = 50)
    private DialogStep dialogStep;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "dialog_payload", columnDefinition = "jsonb")
    private JsonNode dialogPayload;

    @Column(name = "registered_at")
    private Instant registeredAt;

    @Column(name = "last_seen_at")
    private Instant lastSeen;

    @Column
    @Version
    private int version;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;


}
