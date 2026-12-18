package team.startup.gwangsan.adapter.persistence.member;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import team.startup.gwangsan.application.member.data.BalanceMismatch;
import team.startup.gwangsan.application.member.data.ReconcileResult;
import team.startup.gwangsan.application.member.data.ReconcileRule;
import team.startup.gwangsan.application.member.port.out.GwangsanBalancePort;
import team.startup.gwangsan.domain.member.exception.DuplicateGwangsanLedgerException;
import team.startup.gwangsan.domain.member.exception.NotFoundMemberDetailException;
import team.startup.gwangsan.domain.member.model.GwangsanLedgerType;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 잔액은 엔티티 값이 아니라 UPDATE … SET gwangsan = gwangsan + :delta 로 바꾼다.
 * 반영 후 잔액은 1차 캐시의 낡은 엔티티가 아니라 잠금 읽기(FOR UPDATE)로 다시 읽는다.
 * delta 가 0이면 UPDATE 가 행을 바꾸지 않아 REPEATABLE READ 의 일반 SELECT 가 이전 스냅샷을 읽기 때문이다.
 */
@Component
@RequiredArgsConstructor
public class GwangsanBalancePersistenceAdapter implements GwangsanBalancePort {

    private final MemberDetailJpaRepository memberDetailJpaRepository;
    private final GwangsanLedgerJpaRepository gwangsanLedgerJpaRepository;

    @Override
    public int add(long memberId, int delta) {
        if (memberDetailJpaRepository.addGwangsan(memberId, delta) == 0) {
            throw new NotFoundMemberDetailException();
        }
        return memberDetailJpaRepository.findGwangsanForUpdate(memberId).orElseThrow(NotFoundMemberDetailException::new);
    }

    @Override
    public void record(long memberId, int amount, int balanceAfter, GwangsanLedgerType type, Long refId) {
        try {
            gwangsanLedgerJpaRepository.save(GwangsanLedgerJpaEntity.of(memberId, amount, balanceAfter, type, refId));
        } catch (DataIntegrityViolationException e) {
            // 원장 INSERT 가 어길 수 있는 제약은 uk_ledger_idem 뿐이다(FK 없음, NOT NULL 은 코드가 채움).
            throw new DuplicateGwangsanLedgerException();
        }
    }

    @Override
    public Optional<Integer> findCompletedTradeAmount(long tradeCompleteId, long sellerId) {
        return gwangsanLedgerJpaRepository.findTradeCompleteAmount(tradeCompleteId, sellerId);
    }

    @Override
    public ReconcileResult reconcile() {
        List<BalanceMismatch> mismatches = gwangsanLedgerJpaRepository.findMismatches().stream()
                .map(row -> new BalanceMismatch(((Number) row[0]).longValue(), ((Number) row[1]).intValue(),
                        ((Number) row[2]).longValue()))
                .toList();

        Map<ReconcileRule, Long> counts = new EnumMap<>(ReconcileRule.class);
        counts.put(ReconcileRule.BALANCE_MATCHES_LEDGER, (long) mismatches.size());
        counts.put(ReconcileRule.BALANCE_AFTER_CONTINUITY,
                gwangsanLedgerJpaRepository.countLatestBalanceAfterMismatches()
                        + gwangsanLedgerJpaRepository.countBalanceAfterContinuityViolations());
        counts.put(ReconcileRule.TRANSFER_ZERO_SUM, gwangsanLedgerJpaRepository.countTransferZeroSumViolations());
        counts.put(ReconcileRule.TRADE_LEDGER_BIJECTION,
                gwangsanLedgerJpaRepository.countCompletedTradeMissingLedger()
                        + gwangsanLedgerJpaRepository.countOrphanTradeCompleteLedger()
                        + gwangsanLedgerJpaRepository.countApprovedCancelMissingLedger()
                        + gwangsanLedgerJpaRepository.countOrphanTradeCancelLedger());
        counts.put(ReconcileRule.CANCEL_AMOUNT_MATCHES_COMPLETE, gwangsanLedgerJpaRepository.countCancelAmountMismatches());
        counts.put(ReconcileRule.TOTAL_SUPPLY_CONSERVATION, gwangsanLedgerJpaRepository.countTotalSupplyViolations());
        counts.put(ReconcileRule.LEDGER_FORMAT_VALID, gwangsanLedgerJpaRepository.countFormatViolations());

        return new ReconcileResult(mismatches, Map.copyOf(counts));
    }
}
