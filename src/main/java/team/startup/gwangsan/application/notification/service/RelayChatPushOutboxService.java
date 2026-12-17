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
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Supplier;

/**
 * 채팅 푸시 아웃박스 릴레이.
 * DB 트랜잭션을 열지 않고 리스 선점(attempt_count 증가 포함, 짧은 트랜잭션) → 외부 푸시 전송 → 결과 기록(짧은 트랜잭션) 순서로 처리한다.
 * 항목 전송 직전 리스 만료(안전 여유 포함)를 확인해 남은 항목은 다음 주기로 넘기고,
 * 결과 기록은 자신이 선점한 lease_until 과 일치할 때만 조건부로 갱신한다.
 * 영구 실패(PERMANENT_FAILED)는 재시도하지 않고 즉시 FAILED 로 전환하며, 일시 실패(TRANSIENT_FAILED)만 백오프 재시도한다.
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
        return relayBatch(batchSize, () -> LocalDateTime.now(SEOUL));
    }

    public int relayBatch(int batchSize, LocalDateTime fixedNow) {
        return relayBatch(batchSize, () -> fixedNow);
    }

    public int relayBatch(int batchSize, Supplier<LocalDateTime> clock) {
        if (batchSize <= 0) {
            return 0;
        }
        LocalDateTime claimTime = clock.get().truncatedTo(ChronoUnit.MICROS);
        LocalDateTime leaseUntil = claimTime.plus(ChatPushOutboxRetryPolicy.LEASE_DURATION);
        LocalDateTime sendDeadline = leaseUntil.minus(ChatPushOutboxRetryPolicy.LEASE_SAFETY_MARGIN);
        List<ChatPushOutbox> claimed = outboxPort.claimBatch(batchSize, claimTime, leaseUntil);
        int processed = 0;
        for (ChatPushOutbox item : claimed) {
            LocalDateTime beforeSend = clock.get().truncatedTo(ChronoUnit.MICROS);
            if (ChatPushOutboxRetryPolicy.exceededMaxAttempts(item.attemptCount())) {
                if (outboxPort.markFailed(item.id(), leaseUntil, item.attemptCount(),
                        "LEASE_EXPIRED_MAX_ATTEMPTS_EXCEEDED", beforeSend)) {
                    log.error("[ChatPushOutbox] 리스 만료 반복으로 최대 시도({}) 초과하여 FAILED 전환. outboxId={}, messageId={}, attempts={}",
                            ChatPushOutboxRetryPolicy.MAX_ATTEMPTS, item.id(), item.messageId(), item.attemptCount());
                } else {
                    logLeaseLost(item, leaseUntil, "FAILED");
                }
                processed++;
                continue;
            }
            if (!beforeSend.isBefore(sendDeadline)) {
                log.warn("[ChatPushOutbox] 리스 만료 임박으로 남은 항목 전송을 다음 주기로 넘깁니다. processed={}, remaining={}, leaseUntil={}",
                        processed, claimed.size() - processed, leaseUntil);
                break;
            }
            deliver(item, leaseUntil, clock);
            processed++;
        }
        return processed;
    }

    private void deliver(ChatPushOutbox item, LocalDateTime expectedLeaseUntil, Supplier<LocalDateTime> clock) {
        try {
            PushOutcome outcome = sendPushUseCase.send(new SendPushCommand(
                    List.of(item.recipientId()),
                    PushMessage.chatting(item.roomId(), item.messageId())
            ));
            LocalDateTime finishedAt = clock.get().truncatedTo(ChronoUnit.MICROS);
            if (outcome == PushOutcome.SENT || outcome == PushOutcome.NO_TARGET) {
                if (!outboxPort.markSent(item.id(), expectedLeaseUntil, finishedAt)) {
                    logLeaseLost(item, expectedLeaseUntil, "SENT");
                }
                return;
            }
            if (!outcome.isRetryable()) {
                if (outboxPort.markFailed(item.id(), expectedLeaseUntil, item.attemptCount(),
                        "PUSH_PERMANENT_FAILED", finishedAt)) {
                    log.warn("[ChatPushOutbox] 영구 실패로 재시도 없이 FAILED 전환. outboxId={}, messageId={}, roomId={}, recipientId={}",
                            item.id(), item.messageId(), item.roomId(), item.recipientId());
                } else {
                    logLeaseLost(item, expectedLeaseUntil, "FAILED");
                }
                return;
            }
            handleTransientFailure(item, expectedLeaseUntil, "PUSH_TRANSIENT_FAILED", finishedAt);
        } catch (Exception e) {
            LocalDateTime failedAt = clock.get().truncatedTo(ChronoUnit.MICROS);
            log.warn("[ChatPushOutbox] 전송 중 예외 발생. outboxId={}, messageId={}, attempt={}",
                    item.id(), item.messageId(), item.attemptCount(), e);
            handleTransientFailure(item, expectedLeaseUntil, formatError(e), failedAt);
        }
    }

    private void handleTransientFailure(ChatPushOutbox item, LocalDateTime expectedLeaseUntil, String error, LocalDateTime now) {
        int attempts = item.attemptCount();
        if (ChatPushOutboxRetryPolicy.isExhausted(attempts)) {
            if (outboxPort.markFailed(item.id(), expectedLeaseUntil, attempts, error, now)) {
                log.error("[ChatPushOutbox] 최대 재시도({}) 초과로 FAILED 전환. outboxId={}, messageId={}, roomId={}, recipientId={}",
                        ChatPushOutboxRetryPolicy.MAX_ATTEMPTS, item.id(), item.messageId(), item.roomId(), item.recipientId());
            } else {
                logLeaseLost(item, expectedLeaseUntil, "FAILED");
            }
            return;
        }
        LocalDateTime nextRetryAt = now.plus(ChatPushOutboxRetryPolicy.backoffForAttempt(attempts));
        if (!outboxPort.markRetry(item.id(), expectedLeaseUntil, attempts, nextRetryAt, error, now)) {
            logLeaseLost(item, expectedLeaseUntil, "PENDING");
        }
    }

    private void logLeaseLost(ChatPushOutbox item, LocalDateTime expectedLeaseUntil, String targetStatus) {
        log.warn("[ChatPushOutbox] 리스 상실로 {} 결과 기록을 건너뜁니다. outboxId={}, messageId={}, expectedLeaseUntil={}",
                targetStatus, item.id(), item.messageId(), expectedLeaseUntil);
    }

    private static String formatError(Exception e) {
        String message = e.getMessage();
        String raw = message == null || message.isBlank()
                ? e.getClass().getSimpleName()
                : e.getClass().getSimpleName() + ": " + message;
        return raw.length() <= MAX_ERROR_LENGTH ? raw : raw.substring(0, MAX_ERROR_LENGTH);
    }
}
