package team.startup.gwangsan.application.notification.port.in;

import team.startup.gwangsan.application.notification.data.EnqueueChatPushCommand;

public interface EnqueueChatPushUseCase {
    void enqueue(EnqueueChatPushCommand command);
}
