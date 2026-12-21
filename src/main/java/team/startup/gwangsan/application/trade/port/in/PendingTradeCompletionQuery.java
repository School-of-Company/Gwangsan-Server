package team.startup.gwangsan.application.trade.port.in;

public interface PendingTradeCompletionQuery {
    /** 상품에 아직 확정되지 않은 거래 완료 요청이 있는지. */
    boolean existsPending(long productId);
}
