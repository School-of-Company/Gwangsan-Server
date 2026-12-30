package team.startup.gwangsan.application.trade.data;

/** 거래 완료 요청/확정/요청 취소. actorId 는 인증 principal 에서 온 실행자다. */
/** expectedGwangsan 은 요청자가 화면에서 본 광산이다. 있으면 현재 가격과 같아야 한다(구버전 앱은 보내지 않는다). */
public record TradeCompletionCommand(long actorId, long productId, long otherMemberId, Integer expectedGwangsan) {

    public TradeCompletionCommand(long actorId, long productId, long otherMemberId) {
        this(actorId, productId, otherMemberId, null);
    }
}
