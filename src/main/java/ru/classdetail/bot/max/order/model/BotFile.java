package ru.classdetail.bot.max.order.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "bot_files")
public class BotFile {
    @Getter
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Getter
    @Setter
    @Column(name = "max_user_id", nullable = false)
    private Long maxUserId;

    @Setter
    @Getter
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "stored_file_id", unique = true)
    private StoredFile storedFile;

    @Setter
    @Getter
    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;
    @Setter
    @Getter
    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;
    @Setter
    @Getter
    @Column(name = "file_data", nullable = false, columnDefinition = "bytea")
    private byte[] fileData;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Setter
    @Getter
    @Column(name = "expires_at")
    private Instant expiresAt;

    @PrePersist void onCreate() { if (createdAt == null) createdAt = Instant.now(); }

}
