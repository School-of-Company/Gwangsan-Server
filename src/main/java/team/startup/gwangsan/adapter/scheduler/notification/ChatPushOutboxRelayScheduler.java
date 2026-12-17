package team.startup.gwangsan.adapter.scheduler.notification;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import team.startup.gwangsan.application.notification.port.in.RelayChatPushOutboxUseCase;

@Slf4j
@Component
public class ChatPushOutboxRelayScheduler {

    private static final int MAX_BATCHES_PER_TICK = 10;

    private final RelayChatPushOutboxUseCase relayChatPushOutboxUseCase;
    private final int batchSize;

    public ChatPushOutboxRelayScheduler(
            RelayChatPushOutboxUseCase relayChatPushOutboxUseCase,
            @Value("${chat.push.outbox.batch-size:50}") int batchSize) {
        this.relayChatPushOutboxUseCase = relayChatPushOutboxUseCase;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${chat.push.outbox.relay-delay-ms:1000}")
    public void relay() {
        try {
            for (int i = 0; i < MAX_BATCHES_PER_TICK; i++) {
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
