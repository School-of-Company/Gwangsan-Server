package team.startup.gwangsan.application.notification.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.notification.data.ChatPushOutboxCleanupResult;
import team.startup.gwangsan.application.notification.port.in.CleanupChatPushOutboxUseCase;
import team.startup.gwangsan.application.notification.port.out.ChatPushOutboxPort;
import team.startup.gwangsan.domain.notification.policy.ChatPushOutboxRetryPolicy;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Service
@RequiredArgsConstructor
public class CleanupChatPushOutboxService implements CleanupChatPushOutboxUseCase {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final ChatPushOutboxPort outboxPort;

    @Override
    @Transactional
    public ChatPushOutboxCleanupResult cleanup() {
        return cleanup(LocalDateTime.now(SEOUL));
    }

    public ChatPushOutboxCleanupResult cleanup(LocalDateTime now) {
        int deletedSent = outboxPort.deleteSentBefore(now.minusDays(ChatPushOutboxRetryPolicy.SENT_RETENTION_DAYS));
        int deletedFailed = outboxPort.deleteFailedBefore(now.minusDays(ChatPushOutboxRetryPolicy.FAILED_RETENTION_DAYS));
        return new ChatPushOutboxCleanupResult(deletedSent, deletedFailed);
    }
}
