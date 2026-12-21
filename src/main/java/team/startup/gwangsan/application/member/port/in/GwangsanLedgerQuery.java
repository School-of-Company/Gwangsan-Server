package team.startup.gwangsan.application.member.port.in;

import java.util.Optional;

/** 광산 원장 조회 공개 query. 거래 철회 등에서 완료 원장 금액을 확인할 때 사용한다. */
public interface GwangsanLedgerQuery {

    /** 완료 거래 원장(TRADE_COMPLETE, ref_id = tradeCompleteId)의 판매자 행 이동 금액. */
    Optional<Integer> findCompletedTradeAmount(long tradeCompleteId, long sellerId);
}
