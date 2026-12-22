package team.startup.gwangsan.domain.trade.model;

import team.startup.gwangsan.domain.trade.exception.NotTradeCompleteRequesterException;
import team.startup.gwangsan.domain.trade.exception.TradeAlreadyCompleteRequestException;
import team.startup.gwangsan.domain.trade.exception.TradeTermsChangedException;

import java.time.LocalDateTime;

/**
 * 한 상품의 구매자·판매자 사이 거래 완료 요청과 그 결과.
 * id/createdAt 은 저장 후에 채워진다.
 */
public final class TradeComplete {

    private final Long id;
    private final long productId;
    private final long buyerId;
    private final long sellerId;
    private final boolean requestedBySeller;
    private final LocalDateTime createdAt;
    private TradeStatus status;
    private LocalDateTime completedAt;
    /** 요청 시점에 동의한 광산. 이 값이 생기기 전의 요청은 null 이다. */
    private final Integer agreedGwangsan;

    public TradeComplete(Long id, long productId, long buyerId, long sellerId, TradeStatus status,
                         boolean requestedBySeller, LocalDateTime createdAt, LocalDateTime completedAt) {
        this(id, productId, buyerId, sellerId, status, requestedBySeller, createdAt, completedAt, null);
    }

    public TradeComplete(Long id, long productId, long buyerId, long sellerId, TradeStatus status,
                         boolean requestedBySeller, LocalDateTime createdAt, LocalDateTime completedAt,
                         Integer agreedGwangsan) {
        this.agreedGwangsan = agreedGwangsan;
        this.id = id;
        this.productId = productId;
        this.buyerId = buyerId;
        this.sellerId = sellerId;
        this.status = status;
        this.requestedBySeller = requestedBySeller;
        this.createdAt = createdAt;
        this.completedAt = completedAt;
    }

    public static TradeComplete request(long productId, TradeSides sides, int agreedGwangsan) {
        return new TradeComplete(null, productId, sides.buyerId(), sides.sellerId(), TradeStatus.PENDING,
                !sides.actorIsBuyer(), null, null, agreedGwangsan);
    }

    /** 확정 시 옮길 광산. 요청 후 가격이 바뀌었다면 게시글 수정이 요청을 지웠어야 하므로 다르면 거절한다. */
    public int amountToTransfer(int currentGwangsan) {
        if (agreedGwangsan != null && agreedGwangsan != currentGwangsan) {
            throw new TradeTermsChangedException();
        }
        return currentGwangsan;
    }

    /** 요청을 만든 쪽과 호출자의 역할이 같으면 본인 요청을 스스로 확정하려는 것이다. */
    public boolean isRequestedBy(boolean actorIsBuyer) {
        return actorIsBuyer != requestedBySeller;
    }

    public void confirm(boolean actorIsBuyer, LocalDateTime now) {
        if (isRequestedBy(actorIsBuyer)) {
            throw new TradeAlreadyCompleteRequestException();
        }
        this.status = TradeStatus.COMPLETED;
        this.completedAt = now;
    }

    public void validateWithdrawableBy(boolean actorIsBuyer) {
        if (!isRequestedBy(actorIsBuyer)) {
            throw new NotTradeCompleteRequesterException();
        }
    }

    public boolean isParticipant(long memberId) {
        return buyerId == memberId || sellerId == memberId;
    }

    public void rollBack() {
        this.status = TradeStatus.ROLLED_BACK;
    }

    public Long id() { return id; }
    public long productId() { return productId; }
    public long buyerId() { return buyerId; }
    public long sellerId() { return sellerId; }
    public TradeStatus status() { return status; }
    public boolean requestedBySeller() { return requestedBySeller; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime completedAt() { return completedAt; }
    public Integer agreedGwangsan() { return agreedGwangsan; }
}
