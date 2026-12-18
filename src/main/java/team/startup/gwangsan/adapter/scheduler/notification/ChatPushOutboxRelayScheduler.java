package team.startup.gwangsan.adapter.scheduler.notification;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import team.startup.gwangsan.application.notification.port.in.RelayChatPushOutboxUseCase;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * 채팅 푸시 아웃박스 릴레이 스케줄러.
 * 전용 TaskScheduler(chatPushOutboxRelayTaskScheduler)에서 실행되며,
 * 한 번의 스케줄 실행이 과도하게 길어지지 않도록 총 실행 시간 상한(기본 30초)을 둔다.
 */
@Slf4j
@Component
public class ChatPushOutboxRelayScheduler {

    private static final int MAX_BATCHES_PER_TICK = 10;

    private final RelayChatPushOutboxUseCase relayChatPushOutboxUseCase;
    private final int batchSize;
    private final Duration maxTickDuration;
    private final Clock clock;

    @Autowired
    public ChatPushOutboxRelayScheduler(
            RelayChatPushOutboxUseCase relayChatPushOutboxUseCase,
            @Value("${chat.push.outbox.batch-size:50}") int batchSize,
            @Value("${chat.push.outbox.max-tick-ms:30000}") long maxTickMs) {
        this(relayChatPushOutboxUseCase, batchSize, Duration.ofMillis(maxTickMs), Clock.systemUTC());
    }

    ChatPushOutboxRelayScheduler(
            RelayChatPushOutboxUseCase relayChatPushOutboxUseCase,
            int batchSize,
            Duration maxTickDuration,
            Clock clock) {
        this.relayChatPushOutboxUseCase = relayChatPushOutboxUseCase;
        this.batchSize = batchSize;
        this.maxTickDuration = maxTickDuration;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${chat.push.outbox.relay-delay-ms:1000}", scheduler = "chatPushOutboxRelayTaskScheduler")
    public void relay() {
        Instant startedAt = clock.instant();
        try {
            for (int i = 0; i < MAX_BATCHES_PER_TICK; i++) {
                if (i > 0 && Duration.between(startedAt, clock.instant()).compareTo(maxTickDuration) >= 0) {
                    log.info("[ChatPushOutbox] 릴레이 틱 실행 시간 상한({}) 도달로 남은 배치를 다음 주기로 넘깁니다.", maxTickDuration);
                    break;
                }
                int processed = relayChatPushOutboxUseCase.relayBatch(batchSize);
                if (processed < batchSize) {
                    break;
                }
            }
        } catch (Exception e) {
            log.error("[ChatPushOutbox] 릴레이 스케줄러 실행 중 오류 발생", e);
        }
    }
}
