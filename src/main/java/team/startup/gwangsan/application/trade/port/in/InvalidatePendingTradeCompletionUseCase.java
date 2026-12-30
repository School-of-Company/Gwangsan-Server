package team.startup.gwangsan.application.trade.port.in;

public interface InvalidatePendingTradeCompletionUseCase {
    /** 게시글 내용이 바뀌면 대기 중인 거래 완료 요청을 지우고 각 채팅방에 상태를 다시 알린다. */
    void execute(long productId);
}
