package team.startup.gwangsan.application.notification.port.out;

import team.startup.gwangsan.domain.notification.model.ChatPushOutbox;

import java.time.LocalDateTime;
import java.util.List;

public interface ChatPushOutboxPort {

    void enqueue(Long messageId, Long recipientId, Long roomId, LocalDateTime now);

    List<ChatPushOutbox> claimBatch(int batchSize, LocalDateTime now, LocalDateTime leaseUntil);

    boolean markSent(Long outboxId, LocalDateTime expectedLeaseUntil, LocalDateTime sentAt);

    boolean markRetry(Long outboxId, LocalDateTime expectedLeaseUntil, int attemptCount, LocalDateTime nextRetryAt, String lastError, LocalDateTime now);

    boolean markFailed(Long outboxId, LocalDateTime expectedLeaseUntil, int attemptCount, String lastError, LocalDateTime now);

    int deleteSentBefore(LocalDateTime cutoff);

    int deleteFailedBefore(LocalDateTime cutoff);
}
