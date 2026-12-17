package team.startup.gwangsan.adapter.scheduler.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import team.startup.gwangsan.application.notification.data.ChatPushOutboxCleanupResult;
import team.startup.gwangsan.application.notification.port.in.CleanupChatPushOutboxUseCase;

/**
 * 채팅 푸시 아웃박스 일일 정리 스케줄러.
 * SENT 7일, FAILED 30일 경과 행을 매일 새벽 04:15(KST)에 정리한다
 * (고아 이미지 03:00, 정지 해제 매시 정각, 원장 대사 04:30과 겹치지 않음).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatPushOutboxCleanupScheduler {

    private final CleanupChatPushOutboxUseCase cleanupChatPushOutboxUseCase;

    @Scheduled(cron = "0 15 4 * * *", zone = "Asia/Seoul")
    public void cleanup() {
        try {
            ChatPushOutboxCleanupResult result = cleanupChatPushOutboxUseCase.cleanup();
            if (result.deletedSentCount() > 0 || result.deletedFailedCount() > 0) {
                log.info("[ChatPushOutbox] 정리 완료. deletedSent={}, deletedFailed={}",
                        result.deletedSentCount(), result.deletedFailedCount());
            }
        } catch (Exception e) {
            log.error("[ChatPushOutbox] 정리 스케줄러 실행 중 오류 발생", e);
        }
    }
}
