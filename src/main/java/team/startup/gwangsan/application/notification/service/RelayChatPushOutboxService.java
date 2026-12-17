package team.startup.gwangsan.application.notification.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import team.startup.gwangsan.application.notification.data.SendPushCommand;
import team.startup.gwangsan.application.notification.port.in.RelayChatPushOutboxUseCase;
import team.startup.gwangsan.application.notification.port.in.SendPushUseCase;
import team.startup.gwangsan.application.notification.port.out.ChatPushOutboxPort;
import team.startup.gwangsan.domain.notification.model.ChatPushOutbox;
import team.startup.gwangsan.domain.notification.model.PushMessage;
import team.startup.gwangsan.domain.notification.model.PushOutcome;
import team.startup.gwangsan.domain.notification.policy.ChatPushOutboxRetryPolicy;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 채팅 푸시 아웃박스 릴레이.
 * DB 트랜잭션을 열지 않고 리스 선점(짧은 트랜잭션) → 외부 푸시 전송 → 결과 기록(짧은 트랜잭션) 순서로 처리한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RelayChatPushOutboxService implements RelayChatPushOutboxUseCase {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final int MAX_ERROR_LENGTH = 500;

    private final ChatPushOutboxPort outboxPort;
    private final SendPushUseCase sendPushUseCase;

    @Override
    public int relayBatch(int batchSize) {
        return relayBatch(batchSize, LocalDateTime.now(SEOUL));
    }

    public int relayBatch(int batchSize, LocalDateTime now) {
        if (batchSize <= 0) {
            return 0;
        }
        LocalDateTime leaseUntil = now.plus(ChatPushOutboxRetryPolicy.LEASE_DURATION);
        List<ChatPushOutbox> claimed = outboxPort.claimBatch(batchSize, now, leaseUntil);
        for (ChatPushOutbox item : claimed) {
            deliver(item, now);
        }
        return claimed.size();
    }

    private void deliver(ChatPushOutbox item, LocalDateTime now) {
        try {
            PushOutcome outcome = sendPushUseCase.send(new SendPushCommand(
                    List.of(item.recipientId()),
                    PushMessage.chatting(item.roomId(), item.messageId())
            ));
            if (outcome == PushOutcome.SENT || outcome == PushOutcome.NO_TARGET) {
                outboxPort.markSent(item.id(), now);
                return;
            }
            handleFailure(item, "PUSH_DELIVERY_FAILED", now);
        } catch (Exception e) {
            log.warn("[ChatPushOutbox] 전송 중 예외 발생. outboxId={}, messageId={}, attempt={}",
                    item.id(), item.messageId(), item.attemptCount() + 1, e);
            handleFailure(item, formatError(e), now);
        }
    }

    private void handleFailure(ChatPushOutbox item, String error, LocalDateTime now) {
        int nextAttempt = item.attemptCount() + 1;
        if (ChatPushOutboxRetryPolicy.isExhausted(nextAttempt)) {
            outboxPort.markFailed(item.id(), nextAttempt, error, now);
            log.error("[ChatPushOutbox] 최대 재시도({}) 초과로 FAILED 전환. outboxId={}, messageId={}, roomId={}, recipientId={}",
                    ChatPushOutboxRetryPolicy.MAX_ATTEMPTS, item.id(), item.messageId(), item.roomId(), item.recipientId());
            return;
        }
        LocalDateTime nextRetryAt = now.plus(ChatPushOutboxRetryPolicy.backoffForAttempt(nextAttempt));
        outboxPort.markRetry(item.id(), nextAttempt, nextRetryAt, error, now);
    }

    private static String formatError(Exception e) {
        String message = e.getMessage();
        String raw = message == null || message.isBlank()
                ? e.getClass().getSimpleName()
                : e.getClass().getSimpleName() + ": " + message;
        return raw.length() <= MAX_ERROR_LENGTH ? raw : raw.substring(0, MAX_ERROR_LENGTH);
    }
}
