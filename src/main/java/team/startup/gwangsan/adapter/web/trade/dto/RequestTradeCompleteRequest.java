package team.startup.gwangsan.adapter.web.trade.dto;

public record RequestTradeCompleteRequest(
        Long productId,
        Long otherMemberId,
        // 선택. 화면에 보인 광산. 현재 가격과 다르면 409 TRADE_TERMS_CHANGED.
        Integer gwangsan
) {
}
