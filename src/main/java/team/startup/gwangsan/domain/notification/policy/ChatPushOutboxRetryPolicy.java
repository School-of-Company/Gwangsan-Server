package team.startup.gwangsan.domain.notification.policy;

import java.time.Duration;

/**
 * 채팅 푸시 아웃박스 재시도·리스·보관 정책.
 */
public final class ChatPushOutboxRetryPolicy {

    public static final int MAX_ATTEMPTS = 5;
    public static final Duration LEASE_DURATION = Duration.ofSeconds(60);
    public static final Duration LEASE_SAFETY_MARGIN = Duration.ofSeconds(5);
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
