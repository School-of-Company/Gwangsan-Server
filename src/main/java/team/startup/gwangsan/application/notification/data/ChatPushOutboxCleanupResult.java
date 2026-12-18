package team.startup.gwangsan.application.notification.data;

public record ChatPushOutboxCleanupResult(
        int deletedSentCount,
        int deletedFailedCount
) {
}
