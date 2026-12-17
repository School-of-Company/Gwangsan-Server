package team.startup.gwangsan.application.notification.port.in;

public interface RelayChatPushOutboxUseCase {
    int relayBatch(int batchSize);
}
