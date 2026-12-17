package team.startup.gwangsan.domain.notification.model;

import java.time.LocalDateTime;

public record ChatPushOutbox(
        Long id,
        Long messageId,
        Long recipientId,
        Long roomId,
        ChatPushOutboxStatus status,
        int attemptCount,
        LocalDateTime nextRetryAt,
        LocalDateTime leaseUntil,
        LocalDateTime sentAt,
        String lastError,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
