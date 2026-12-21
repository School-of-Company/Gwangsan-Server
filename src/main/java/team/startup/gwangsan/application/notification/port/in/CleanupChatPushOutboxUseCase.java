package team.startup.gwangsan.application.notification.port.in;

import team.startup.gwangsan.application.notification.data.ChatPushOutboxCleanupResult;

public interface CleanupChatPushOutboxUseCase {
    ChatPushOutboxCleanupResult cleanup();
}
