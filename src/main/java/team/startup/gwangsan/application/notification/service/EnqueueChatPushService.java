package team.startup.gwangsan.application.notification.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.notification.data.EnqueueChatPushCommand;
import team.startup.gwangsan.application.notification.port.in.EnqueueChatPushUseCase;
import team.startup.gwangsan.application.notification.port.out.ChatPushOutboxPort;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Service
@RequiredArgsConstructor
public class EnqueueChatPushService implements EnqueueChatPushUseCase {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final ChatPushOutboxPort outboxPort;

    @Override
    @Transactional
    public void enqueue(EnqueueChatPushCommand command) {
        enqueue(command, LocalDateTime.now(SEOUL));
    }

    void enqueue(EnqueueChatPushCommand command, LocalDateTime now) {
        outboxPort.enqueue(command.messageId(), command.recipientId(), command.roomId(), now);
    }
}
