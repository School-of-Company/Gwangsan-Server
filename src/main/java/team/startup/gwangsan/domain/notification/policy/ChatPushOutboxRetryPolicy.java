package team.startup.gwangsan.domain.notification.policy;

import java.time.Duration;

/**
 * 채팅 푸시 아웃박스 재시도·리스·보관 정책.
 *
 * <p>리스 및 안전 여유 산정 근거:
 * Expo Push 1건 전송은 공용 RetryTemplate 3회 × WebClient block(5초) + 1초 고정 백오프 2회로
 * 최악 약 17초가 걸린다. 여기에 Redis 토큰 조회와 DB 상태 갱신 여유를 더해 안전 여유를 25초로 두고,
 * 1배치 처리 가용 시간(65초)을 확보하기 위해 리스 시간을 90초로 설정한다.
 */
public final class ChatPushOutboxRetryPolicy {

    public static final int MAX_ATTEMPTS = 5;
    public static final Duration LEASE_DURATION = Duration.ofSeconds(90);
    public static final Duration LEASE_SAFETY_MARGIN = Duration.ofSeconds(25);
    public static final int SENT_RETENTION_DAYS = 7;
    public static final int FAILED_RETENTION_DAYS = 30;

    private static final Duration[] BACKOFFS = {
            Duration.ofSeconds(10),
            Duration.ofSeconds(30),
            Duration.ofSeconds(90),
            Duration.ofSeconds(270)
    };

    private ChatPushOutboxRetryPolicy() {
    }

    public static boolean isExhausted(int attemptCount) {
        return attemptCount >= MAX_ATTEMPTS;
    }

    public static boolean exceededMaxAttempts(int attemptCount) {
        return attemptCount > MAX_ATTEMPTS;
    }

    /**
     * 실패 횟수(1-based)에 해당하는 다음 재시도 백오프를 돌려준다.
     */
    public static Duration backoffForAttempt(int attemptCount) {
        if (attemptCount <= 0) {
            return BACKOFFS[0];
        }
        int index = Math.min(attemptCount - 1, BACKOFFS.length - 1);
        return BACKOFFS[index];
    }
}
