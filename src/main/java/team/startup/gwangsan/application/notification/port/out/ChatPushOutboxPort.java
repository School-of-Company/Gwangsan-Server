package team.startup.gwangsan.application.notification.port.out;

import team.startup.gwangsan.domain.notification.model.ChatPushOutbox;

import java.time.LocalDateTime;
import java.util.List;

public interface ChatPushOutboxPort {

    void enqueue(Long messageId, Long recipientId, Long roomId, LocalDateTime now);

    List<ChatPushOutbox> claimBatch(int batchSize, LocalDateTime now, LocalDateTime leaseUntil);

    void markSent(Long outboxId, LocalDateTime sentAt);

    void markRetry(Long outboxId, int attemptCount, LocalDateTime nextRetryAt, String lastError, LocalDateTime now);

    void markFailed(Long outboxId, int attemptCount, String lastError, LocalDateTime now);

    int deleteSentBefore(LocalDateTime cutoff);

    int deleteFailedBefore(LocalDateTime cutoff);
}
