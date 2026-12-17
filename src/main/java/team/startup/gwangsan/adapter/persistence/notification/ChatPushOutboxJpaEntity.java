package team.startup.gwangsan.adapter.persistence.notification;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import team.startup.gwangsan.domain.notification.model.ChatPushOutboxStatus;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        name = "tbl_chat_push_outbox",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_chat_push_outbox_message_id", columnNames = "message_id")
        },
        indexes = {
                @Index(name = "idx_chat_push_outbox_pending", columnList = "status, next_retry_at, outbox_id"),
                @Index(name = "idx_chat_push_outbox_lease", columnList = "status, lease_until, outbox_id"),
                @Index(name = "idx_chat_push_outbox_cleanup_sent", columnList = "status, sent_at"),
                @Index(name = "idx_chat_push_outbox_cleanup_failed", columnList = "status, updated_at")
        }
)
public class ChatPushOutboxJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "outbox_id")
    private Long id;

    @Column(name = "message_id", nullable = false)
    private Long messageId;

    @Column(name = "recipient_id", nullable = false)
    private Long recipientId;

    @Column(name = "room_id", nullable = false)
    private Long roomId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 16)
    private ChatPushOutboxStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_retry_at")
    private LocalDateTime nextRetryAt;

    @Column(name = "lease_until")
    private LocalDateTime leaseUntil;

    @Column(name = "sent_at")
    private LocalDateTime sentAt;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Builder
    public ChatPushOutboxJpaEntity(Long messageId,
                                   Long recipientId,
                                   Long roomId,
                                   ChatPushOutboxStatus status,
                                   int attemptCount,
                                   LocalDateTime nextRetryAt,
                                   LocalDateTime leaseUntil,
                                   LocalDateTime sentAt,
                                   String lastError,
                                   LocalDateTime createdAt,
                                   LocalDateTime updatedAt) {
        this.messageId = messageId;
        this.recipientId = recipientId;
        this.roomId = roomId;
        this.status = status;
        this.attemptCount = attemptCount;
        this.nextRetryAt = nextRetryAt;
        this.leaseUntil = leaseUntil;
        this.sentAt = sentAt;
        this.lastError = lastError;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }
}
