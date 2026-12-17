package team.startup.gwangsan.adapter.integration.chat;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import team.startup.gwangsan.application.chat.port.out.ChatPushPort;
import team.startup.gwangsan.application.notification.data.EnqueueChatPushCommand;
import team.startup.gwangsan.application.notification.port.in.EnqueueChatPushUseCase;

/**
 * chat → notification. 메시지 저장 트랜잭션 안에서 채팅 푸시 아웃박스 행을 기록한다.
 */
@Component
@RequiredArgsConstructor
public class ChatPushBridge implements ChatPushPort {

    private final EnqueueChatPushUseCase enqueueChatPushUseCase;

    @Override
    public void notifyNewMessage(Long messageId, Long recipientId, Long roomId) {
        enqueueChatPushUseCase.enqueue(new EnqueueChatPushCommand(messageId, recipientId, roomId));
    }
}
