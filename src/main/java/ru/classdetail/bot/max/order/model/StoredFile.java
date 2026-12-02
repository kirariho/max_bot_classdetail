package ru.classdetail.bot.max.order.model;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import ru.classdetail.bot.model.BotUser;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "stored_file")
public class StoredFile {

    @Setter(AccessLevel.NONE)
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private BotUser user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id")
    private BotOrder order;

    @Column(nullable = false, length = 10)
    private String direction;
    @Column(nullable = false, length = 30)
    private String kind;
    @Column(name = "original_name", length = 255)
    private String originalName;
    @Column(name = "content_type", length = 100)
    private String contentType;
    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;
    @Column(nullable = false, length = 10)
    private String storage;
    @Column(name = "storage_path", nullable = false, length = 500)
    private String storagePath;
    @Column(name = "max_file_id")
    private Long maxFileId;
    @Column(name = "max_token", length = 255)
    private String maxToken;
    @Column(name = "checksum_sha256", length = 255)
    private String checksumSha256;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "expires_at")
    private Instant expiresAt;

    @PrePersist void onCreate() { if (createdAt == null) createdAt = Instant.now(); }

}
