package team.startup.gwangsan.domain.notification.policy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ChatPushOutboxRetryPolicy 단위 테스트")
class ChatPushOutboxRetryPolicyTest {

    @Test
    @DisplayName("안전 여유는 Expo 1건 최악 소요(17초)보다 크고 리스보다 짧다")
    void it_has_safe_lease_and_margin() {
        assertThat(ChatPushOutboxRetryPolicy.LEASE_SAFETY_MARGIN).isGreaterThanOrEqualTo(Duration.ofSeconds(20));
        assertThat(ChatPushOutboxRetryPolicy.LEASE_DURATION).isGreaterThan(ChatPushOutboxRetryPolicy.LEASE_SAFETY_MARGIN);
    }

    @Test
    @DisplayName("실패 횟수별 지수 백오프와 최대 시도 횟수 판별을 정확히 계산한다")
    void it_calculates_exponential_backoff_and_exhaustion() {
        assertThat(ChatPushOutboxRetryPolicy.backoffForAttempt(0)).isEqualTo(Duration.ofSeconds(10));
        assertThat(ChatPushOutboxRetryPolicy.backoffForAttempt(1)).isEqualTo(Duration.ofSeconds(10));
        assertThat(ChatPushOutboxRetryPolicy.backoffForAttempt(2)).isEqualTo(Duration.ofSeconds(30));
        assertThat(ChatPushOutboxRetryPolicy.backoffForAttempt(3)).isEqualTo(Duration.ofSeconds(90));
        assertThat(ChatPushOutboxRetryPolicy.backoffForAttempt(4)).isEqualTo(Duration.ofSeconds(270));
        assertThat(ChatPushOutboxRetryPolicy.backoffForAttempt(5)).isEqualTo(Duration.ofSeconds(270));

        assertThat(ChatPushOutboxRetryPolicy.isExhausted(4)).isFalse();
        assertThat(ChatPushOutboxRetryPolicy.isExhausted(5)).isTrue();
        assertThat(ChatPushOutboxRetryPolicy.exceededMaxAttempts(5)).isFalse();
        assertThat(ChatPushOutboxRetryPolicy.exceededMaxAttempts(6)).isTrue();
    }
}
