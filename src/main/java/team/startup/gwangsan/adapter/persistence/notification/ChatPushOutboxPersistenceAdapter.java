package team.startup.gwangsan.adapter.persistence.notification;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.notification.port.out.ChatPushOutboxPort;
import team.startup.gwangsan.domain.notification.model.ChatPushOutbox;
import team.startup.gwangsan.domain.notification.model.ChatPushOutboxStatus;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ChatPushOutboxPersistenceAdapter implements ChatPushOutboxPort {

    private final EntityManager entityManager;

    @Override
    @Transactional
    public void enqueue(Long messageId, Long recipientId, Long roomId, LocalDateTime now) {
        entityManager.createNativeQuery("""
                        INSERT INTO tbl_chat_push_outbox
                            (message_id, recipient_id, room_id, status, attempt_count, next_retry_at, created_at, updated_at)
                        VALUES (:messageId, :recipientId, :roomId, 'PENDING', 0, :now, :now, :now)
                        ON DUPLICATE KEY UPDATE outbox_id = outbox_id
                        """)
                .setParameter("messageId", messageId)
                .setParameter("recipientId", recipientId)
                .setParameter("roomId", roomId)
                .setParameter("now", Timestamp.valueOf(now))
                .executeUpdate();
    }

    /**
     * idx_chat_push_outbox_pending 과 idx_chat_push_outbox_lease 를 각각 타도록
     * PENDING 선점과 만료된 PROCESSING 선점을 별도 쿼리로 실행하고, 선점 시점에 attempt_count 를 1 올린다.
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @SuppressWarnings("unchecked")
    public List<ChatPushOutbox> claimBatch(int batchSize, LocalDateTime now, LocalDateTime leaseUntil) {
        Timestamp nowTs = Timestamp.valueOf(now);
        Timestamp leaseTs = Timestamp.valueOf(leaseUntil);

        List<Object[]> rows = new ArrayList<>(entityManager.createNativeQuery("""
                        SELECT outbox_id, message_id, recipient_id, room_id, status, attempt_count,
                               next_retry_at, lease_until, sent_at, last_error, created_at, updated_at
                        FROM tbl_chat_push_outbox
                        WHERE status = 'PENDING' AND next_retry_at <= :now
                        ORDER BY next_retry_at ASC, outbox_id ASC
                        LIMIT :batchSize
                        FOR UPDATE SKIP LOCKED
                        """)
                .setParameter("now", nowTs)
                .setParameter("batchSize", batchSize)
                .getResultList());

        int remaining = batchSize - rows.size();
        if (remaining > 0) {
            rows.addAll(entityManager.createNativeQuery("""
                            SELECT outbox_id, message_id, recipient_id, room_id, status, attempt_count,
                                   next_retry_at, lease_until, sent_at, last_error, created_at, updated_at
                            FROM tbl_chat_push_outbox
                            WHERE status = 'PROCESSING' AND lease_until <= :now
                            ORDER BY lease_until ASC, outbox_id ASC
                            LIMIT :remaining
                            FOR UPDATE SKIP LOCKED
                            """)
                    .setParameter("now", nowTs)
                    .setParameter("remaining", remaining)
                    .getResultList());
        }

        if (rows.isEmpty()) {
            return List.of();
        }

        List<Long> ids = new ArrayList<>(rows.size());
        List<ChatPushOutbox> claimed = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            Long id = ((Number) row[0]).longValue();
            int nextAttemptCount = ((Number) row[5]).intValue() + 1;
            ids.add(id);
            claimed.add(new ChatPushOutbox(
                    id,
                    ((Number) row[1]).longValue(),
                    ((Number) row[2]).longValue(),
                    ((Number) row[3]).longValue(),
                    ChatPushOutboxStatus.PROCESSING,
                    nextAttemptCount,
                    toLocalDateTime(row[6]),
                    leaseUntil,
                    toLocalDateTime(row[8]),
                    (String) row[9],
                    toLocalDateTime(row[10]),
                    now
            ));
        }

        entityManager.createNativeQuery("""
                        UPDATE tbl_chat_push_outbox
                        SET status = 'PROCESSING',
                            attempt_count = attempt_count + 1,
                            lease_until = :leaseUntil,
                            updated_at = :now
                        WHERE outbox_id IN (:ids)
                        """)
                .setParameter("leaseUntil", leaseTs)
                .setParameter("now", nowTs)
                .setParameter("ids", ids)
                .executeUpdate();

        return claimed;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markSent(Long outboxId, LocalDateTime expectedLeaseUntil, LocalDateTime sentAt) {
        Timestamp ts = Timestamp.valueOf(sentAt);
        return entityManager.createNativeQuery("""
                        UPDATE tbl_chat_push_outbox
                        SET status = 'SENT',
                            sent_at = :sentAt,
                            lease_until = NULL,
                            next_retry_at = NULL,
                            last_error = NULL,
                            updated_at = :sentAt
                        WHERE outbox_id = :outboxId
                          AND status = 'PROCESSING'
                          AND lease_until = :expectedLeaseUntil
                        """)
                .setParameter("sentAt", ts)
                .setParameter("outboxId", outboxId)
                .setParameter("expectedLeaseUntil", Timestamp.valueOf(expectedLeaseUntil))
                .executeUpdate() > 0;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markRetry(Long outboxId, LocalDateTime expectedLeaseUntil, int attemptCount, LocalDateTime nextRetryAt, String lastError, LocalDateTime now) {
        return entityManager.createNativeQuery("""
                        UPDATE tbl_chat_push_outbox
                        SET status = 'PENDING',
                            attempt_count = :attemptCount,
                            next_retry_at = :nextRetryAt,
                            lease_until = NULL,
                            last_error = :lastError,
                            updated_at = :now
                        WHERE outbox_id = :outboxId
                          AND status = 'PROCESSING'
                          AND lease_until = :expectedLeaseUntil
                        """)
                .setParameter("attemptCount", attemptCount)
                .setParameter("nextRetryAt", Timestamp.valueOf(nextRetryAt))
                .setParameter("lastError", lastError)
                .setParameter("now", Timestamp.valueOf(now))
                .setParameter("outboxId", outboxId)
                .setParameter("expectedLeaseUntil", Timestamp.valueOf(expectedLeaseUntil))
                .executeUpdate() > 0;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markFailed(Long outboxId, LocalDateTime expectedLeaseUntil, int attemptCount, String lastError, LocalDateTime now) {
        return entityManager.createNativeQuery("""
                        UPDATE tbl_chat_push_outbox
                        SET status = 'FAILED',
                            attempt_count = :attemptCount,
                            next_retry_at = NULL,
                            lease_until = NULL,
                            last_error = :lastError,
                            updated_at = :now
                        WHERE outbox_id = :outboxId
                          AND status = 'PROCESSING'
                          AND lease_until = :expectedLeaseUntil
                        """)
                .setParameter("attemptCount", attemptCount)
                .setParameter("lastError", lastError)
                .setParameter("now", Timestamp.valueOf(now))
                .setParameter("outboxId", outboxId)
                .setParameter("expectedLeaseUntil", Timestamp.valueOf(expectedLeaseUntil))
                .executeUpdate() > 0;
    }

    @Override
    @Transactional
    public int deleteSentBefore(LocalDateTime cutoff) {
        return entityManager.createNativeQuery("""
                        DELETE FROM tbl_chat_push_outbox
                        WHERE status = 'SENT' AND sent_at < :cutoff
                        """)
                .setParameter("cutoff", Timestamp.valueOf(cutoff))
                .executeUpdate();
    }

    @Override
    @Transactional
    public int deleteFailedBefore(LocalDateTime cutoff) {
        return entityManager.createNativeQuery("""
                        DELETE FROM tbl_chat_push_outbox
                        WHERE status = 'FAILED' AND updated_at < :cutoff
                        """)
                .setParameter("cutoff", Timestamp.valueOf(cutoff))
                .executeUpdate();
    }

    private static LocalDateTime toLocalDateTime(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDateTime ldt) {
            return ldt;
        }
        if (value instanceof Timestamp ts) {
            return ts.toLocalDateTime();
        }
        throw new IllegalStateException("Unexpected timestamp type: " + value.getClass().getName());
    }
}
