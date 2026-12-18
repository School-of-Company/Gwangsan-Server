package team.startup.gwangsan.application.member.port.out;

import team.startup.gwangsan.application.member.data.ReconcileResult;
import team.startup.gwangsan.domain.member.model.GwangsanLedgerType;

import java.util.Optional;

/** 회원 잔액의 원자적 갱신과 원장 기록. 모두 호출자 트랜잭션 안에서 실행된다. */
public interface GwangsanBalancePort {

    /** 원자적 가산. 반영 후 잔액을 반환한다. 대상 행이 없으면 NotFoundMemberDetailException. */
    int add(long memberId, int delta);

    /** 같은 (type, refId, memberId) 가 이미 있으면 DuplicateGwangsanLedgerException(409)으로 트랜잭션 전체가 롤백된다. */
    void record(long memberId, int amount, int balanceAfter, GwangsanLedgerType type, Long refId);

    /** 완료 거래 원장(TRADE_COMPLETE, ref_id = tradeCompleteId, member_id = sellerId)의 이동 금액. V14 이전 거래는 empty. */
    Optional<Integer> findCompletedTradeAmount(long tradeCompleteId, long sellerId);

    /** 원장 대사 규칙(R1~R7) 전체를 실행하고 R1 상세와 규칙별 위반 건수를 돌려준다. */
    ReconcileResult reconcile();
}
