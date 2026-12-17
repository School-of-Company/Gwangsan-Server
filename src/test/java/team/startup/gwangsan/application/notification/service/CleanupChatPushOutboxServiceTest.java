package team.startup.gwangsan.application.notification.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import team.startup.gwangsan.application.notification.data.ChatPushOutboxCleanupResult;
import team.startup.gwangsan.application.notification.port.out.ChatPushOutboxPort;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("CleanupChatPushOutboxService 단위 테스트")
class CleanupChatPushOutboxServiceTest {

    @Mock private ChatPushOutboxPort outboxPort;
    @InjectMocks private CleanupChatPushOutboxService service;

    @Test
    @DisplayName("SENT 는 7일, FAILED 는 30일 경과 행을 삭제하고 삭제 건수를 반환한다")
    void it_deletes_sent_after_7_days_and_failed_after_30_days() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 17, 4, 15, 0);
        when(outboxPort.deleteSentBefore(now.minusDays(7))).thenReturn(12);
        when(outboxPort.deleteFailedBefore(now.minusDays(30))).thenReturn(3);

        ChatPushOutboxCleanupResult result = service.cleanup(now);

        assertThat(result).isEqualTo(new ChatPushOutboxCleanupResult(12, 3));
        verify(outboxPort).deleteSentBefore(now.minusDays(7));
        verify(outboxPort).deleteFailedBefore(now.minusDays(30));
    }
}
