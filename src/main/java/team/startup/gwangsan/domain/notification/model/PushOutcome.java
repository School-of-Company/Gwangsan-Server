package team.startup.gwangsan.domain.notification.model;

public enum PushOutcome {
    SENT,
    NO_TARGET,
    TRANSIENT_FAILED,
    PERMANENT_FAILED;

    public boolean isFailed() {
        return this == TRANSIENT_FAILED || this == PERMANENT_FAILED;
    }

    public boolean isRetryable() {
        return this == TRANSIENT_FAILED;
    }
}
