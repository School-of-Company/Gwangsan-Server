package team.startup.gwangsan.application.notification.data;

public record EnqueueChatPushCommand(
        Long messageId,
        Long recipientId,
        Long roomId
) {
}
