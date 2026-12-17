package team.startup.gwangsan.application.notification.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import team.startup.gwangsan.application.notification.data.SendPushCommand;
import team.startup.gwangsan.application.notification.port.in.SendPushUseCase;
import team.startup.gwangsan.application.notification.port.out.ChatPushOutboxPort;
import team.startup.gwangsan.domain.notification.model.ChatPushOutbox;
import team.startup.gwangsan.domain.notification.model.ChatPushOutboxStatus;
import team.startup.gwangsan.domain.notification.model.NotificationType;
import team.startup.gwangsan.domain.notification.model.PushOutcome;
import team.startup.gwangsan.domain.notification.policy.ChatPushOutboxRetryPolicy;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("RelayChatPushOutboxService 단위 테스트")
class RelayChatPushOutboxServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 17, 12, 0, 0);
    private static final LocalDateTime LEASE_UNTIL = NOW.plus(ChatPushOutboxRetryPolicy.LEASE_DURATION);

    @Mock private ChatPushOutboxPort outboxPort;
    @Mock private SendPushUseCase sendPushUseCase;
    @InjectMocks private RelayChatPushOutboxService service;

    private static ChatPushOutbox item(long id, long messageId, int attemptCount) {
        return new ChatPushOutbox(
                id, messageId, 20L, 10L, ChatPushOutboxStatus.PROCESSING,
                attemptCount, NOW, LEASE_UNTIL, null, null, NOW, NOW
        );
    }

    @Test
    @DisplayName("전송 성공 시 messageId 를 collapseKey 로 보내고 선점한 lease_until 조건으로 SENT 표시한다")
    void it_marks_sent_on_success_with_message_id_collapse_key() {
        when(outboxPort.claimBatch(10, NOW, LEASE_UNTIL)).thenReturn(List.of(item(1L, 9001L, 0)));
        when(sendPushUseCase.send(any())).thenReturn(PushOutcome.SENT);
        when(outboxPort.markSent(1L, LEASE_UNTIL, NOW)).thenReturn(true);

        int processed = service.relayBatch(10, NOW);

        assertThat(processed).isEqualTo(1);
        ArgumentCaptor<SendPushCommand> captor = ArgumentCaptor.forClass(SendPushCommand.class);
        verify(sendPushUseCase).send(captor.capture());
        SendPushCommand sent = captor.getValue();
        assertThat(sent.recipientMemberIds()).containsExactly(20L);
        assertThat(sent.message().type()).isEqualTo(NotificationType.CHATTING);
        assertThat(sent.message().sourceId()).isEqualTo(10L);
        assertThat(sent.message().collapseKey()).isEqualTo("9001");
        verify(outboxPort).markSent(1L, LEASE_UNTIL, NOW);
    }

    @Test
    @DisplayName("대상 토큰이 없으면(NO_TARGET) 재시도하지 않고 SENT 로 완료한다")
    void it_marks_sent_when_no_target() {
        when(outboxPort.claimBatch(10, NOW, LEASE_UNTIL)).thenReturn(List.of(item(1L, 9002L, 0)));
        when(sendPushUseCase.send(any())).thenReturn(PushOutcome.NO_TARGET);
        when(outboxPort.markSent(1L, LEASE_UNTIL, NOW)).thenReturn(true);

        service.relayBatch(10, NOW);

        verify(outboxPort).markSent(1L, LEASE_UNTIL, NOW);
    }

    @Test
    @DisplayName("전송 실패 시 1~4회는 지수 백오프로 재시도 예약하고 5회째에는 FAILED 로 전환한다")
    void it_schedules_backoff_retries_and_marks_failed_on_fifth_failure() {
        long[] expectedBackoffSeconds = {10, 30, 90, 270};
        for (int attempt = 0; attempt < 4; attempt++) {
            LocalDateTime at = NOW.plusMinutes(attempt * 10L);
            LocalDateTime lease = at.plus(ChatPushOutboxRetryPolicy.LEASE_DURATION);
            when(outboxPort.claimBatch(10, at, lease)).thenReturn(List.of(item(1L, 9003L, attempt)));
            when(sendPushUseCase.send(any())).thenReturn(PushOutcome.FAILED);
            when(outboxPort.markRetry(1L, lease, attempt + 1, at.plusSeconds(expectedBackoffSeconds[attempt]),
                    "PUSH_DELIVERY_FAILED", at)).thenReturn(true);

            service.relayBatch(10, at);

            verify(outboxPort).markRetry(
                    eq(1L),
                    eq(lease),
                    eq(attempt + 1),
                    eq(at.plusSeconds(expectedBackoffSeconds[attempt])),
                    eq("PUSH_DELIVERY_FAILED"),
                    eq(at)
            );
        }

        LocalDateTime fifthAt = NOW.plusHours(1);
        LocalDateTime fifthLease = fifthAt.plus(ChatPushOutboxRetryPolicy.LEASE_DURATION);
        when(outboxPort.claimBatch(10, fifthAt, fifthLease)).thenReturn(List.of(item(1L, 9003L, 4)));
        when(sendPushUseCase.send(any())).thenReturn(PushOutcome.FAILED);
        when(outboxPort.markFailed(1L, fifthLease, 5, "PUSH_DELIVERY_FAILED", fifthAt)).thenReturn(true);

        service.relayBatch(10, fifthAt);

        verify(outboxPort).markFailed(1L, fifthLease, 5, "PUSH_DELIVERY_FAILED", fifthAt);
    }

    @Test
    @DisplayName("전송 중 예외가 나도 백오프 재시도로 기록하고 예외를 전파하지 않는다")
    void it_handles_exception_as_retryable_failure() {
        when(outboxPort.claimBatch(10, NOW, LEASE_UNTIL)).thenReturn(List.of(item(2L, 9004L, 0)));
        when(sendPushUseCase.send(any())).thenThrow(new IllegalStateException("redis down"));
        when(outboxPort.markRetry(2L, LEASE_UNTIL, 1, NOW.plusSeconds(10), "IllegalStateException: redis down", NOW))
                .thenReturn(true);

        int processed = service.relayBatch(10, NOW);

        assertThat(processed).isEqualTo(1);
        verify(outboxPort).markRetry(2L, LEASE_UNTIL, 1, NOW.plusSeconds(10), "IllegalStateException: redis down", NOW);
    }

    @Test
    @DisplayName("앞선 항목 전송 중 리스 만료 임박(여유 시간 이내)에 도달하면 남은 항목은 보내지 않고 다음 주기로 넘긴다")
    void it_skips_remaining_items_when_lease_approaches_expiry() {
        AtomicReference<LocalDateTime> current = new AtomicReference<>(NOW);
        when(outboxPort.claimBatch(10, NOW, LEASE_UNTIL))
                .thenReturn(List.of(item(1L, 9005L, 0), item(2L, 9006L, 0)));
        when(sendPushUseCase.send(any())).thenAnswer(invocation -> {
            // 첫 항목 전송이 55초 걸려 leaseUntil(60s) - safetyMargin(5s) 에 도달한 상황을 흉내낸다.
            current.set(NOW.plusSeconds(55));
            return PushOutcome.SENT;
        });
        when(outboxPort.markSent(1L, LEASE_UNTIL, NOW.plusSeconds(55))).thenReturn(true);

        int processed = service.relayBatch(10, current::get);

        assertThat(processed).isEqualTo(1);
        verify(sendPushUseCase, times(1)).send(any());
        verify(outboxPort).markSent(1L, LEASE_UNTIL, NOW.plusSeconds(55));
    }

    @Test
    @DisplayName("batchSize 가 0 이하면 아무 작업도 하지 않는다")
    void it_ignores_non_positive_batch_size() {
        assertThat(service.relayBatch(0, NOW)).isZero();
        verifyNoInteractions(outboxPort, sendPushUseCase);
    }
}
