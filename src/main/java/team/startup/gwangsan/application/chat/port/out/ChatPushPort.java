package team.startup.gwangsan.application.chat.port.out;

public interface ChatPushPort {
    /** 새 채팅 푸시. 메시지 저장과 같은 트랜잭션에서 아웃박스에 기록한다. */
    void notifyNewMessage(Long messageId, Long recipientId, Long roomId);
}
