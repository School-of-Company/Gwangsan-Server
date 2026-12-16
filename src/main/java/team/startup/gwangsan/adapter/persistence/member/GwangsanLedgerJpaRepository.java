package team.startup.gwangsan.adapter.persistence.member;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface GwangsanLedgerJpaRepository extends JpaRepository<GwangsanLedgerJpaEntity, Long> {

    /** R1: [member_id, gwangsan, ledger_sum]. 탈퇴 회원은 상세가 없어 자연히 빠진다. */
    @Query(value = """
            SELECT d.member_id, d.gwangsan, COALESCE(SUM(l.amount), 0) AS ledger_sum
            FROM tbl_member_detail d LEFT JOIN tbl_gwangsan_ledger l ON l.member_id = d.member_id
            GROUP BY d.member_id, d.gwangsan
            HAVING d.gwangsan <> ledger_sum
            """, nativeQuery = true)
    List<Object[]> findMismatches();

    /** R2-a: 회원의 마지막 원장 행 balance_after 가 현재 잔액과 다른 건수. */
    @Query(value = """
            SELECT COUNT(*)
            FROM tbl_member_detail d
            JOIN tbl_gwangsan_ledger l ON l.ledger_id = (
                SELECT MAX(l2.ledger_id) FROM tbl_gwangsan_ledger l2 WHERE l2.member_id = d.member_id
            )
            WHERE d.gwangsan <> l.balance_after
            """, nativeQuery = true)
    long countLatestBalanceAfterMismatches();

    /** R2-b: 원장 행의 balance_after 가 직전 행 balance_after + amount 와 다른 건수. */
    @Query(value = """
            SELECT COUNT(*) FROM (
                SELECT amount, balance_after,
                       LAG(balance_after) OVER (PARTITION BY member_id ORDER BY ledger_id) AS prev_balance
                FROM tbl_gwangsan_ledger
            ) t
            WHERE prev_balance IS NOT NULL AND balance_after <> prev_balance + amount
            """, nativeQuery = true)
    long countBalanceAfterContinuityViolations();

    /** R3: TRADE_COMPLETE / TRADE_CANCEL 중 (type, ref_id) 가 2행이 아니거나 합이 0 이 아닌 건수. */
    @Query(value = """
            SELECT COUNT(*) FROM (
                SELECT type, ref_id
                FROM tbl_gwangsan_ledger
                WHERE type IN ('TRADE_COMPLETE', 'TRADE_CANCEL')
                GROUP BY type, ref_id
                HAVING COUNT(*) <> 2 OR SUM(amount) <> 0
            ) t
            """, nativeQuery = true)
    long countTransferZeroSumViolations();

    /** R4-a: V14 이관 이후 COMPLETED/ROLLED_BACK 거래 중 TRADE_COMPLETE 원장이 없는 건수. */
    @Query(value = """
            SELECT COUNT(*)
            FROM tbl_trade_complete t
            LEFT JOIN tbl_gwangsan_ledger l ON l.type = 'TRADE_COMPLETE' AND l.ref_id = t.trade_id
            WHERE t.status IN ('COMPLETED', 'ROLLED_BACK')
              AND t.completed_at > COALESCE(
                  (SELECT MIN(created_at) FROM tbl_gwangsan_ledger WHERE type = 'OPENING_BALANCE'),
                  '1970-01-01 00:00:00'
              )
              AND l.ledger_id IS NULL
            """, nativeQuery = true)
    long countCompletedTradeMissingLedger();

    /** R4-b: TRADE_COMPLETE 원장이 가리키는 거래가 없거나 완료/철회 상태가 아닌 건수. */
    @Query(value = """
            SELECT COUNT(*)
            FROM tbl_gwangsan_ledger l
            LEFT JOIN tbl_trade_complete t ON t.trade_id = l.ref_id
            WHERE l.type = 'TRADE_COMPLETE'
              AND (t.trade_id IS NULL OR t.status NOT IN ('COMPLETED', 'ROLLED_BACK'))
            """, nativeQuery = true)
    long countOrphanTradeCompleteLedger();

    /** R4-c: V14 이관 이후 APPROVED 철회 중 TRADE_CANCEL 원장이 없는 건수. */
    @Query(value = """
            SELECT COUNT(*)
            FROM tbl_trade_cancel c
            LEFT JOIN tbl_gwangsan_ledger l ON l.type = 'TRADE_CANCEL' AND l.ref_id = c.trade_cancel_id
            WHERE c.status = 'APPROVED'
              AND c.created_at > COALESCE(
                  (SELECT MIN(created_at) FROM tbl_gwangsan_ledger WHERE type = 'OPENING_BALANCE'),
                  '1970-01-01 00:00:00'
              )
              AND l.ledger_id IS NULL
            """, nativeQuery = true)
    long countApprovedCancelMissingLedger();

    /** R4-d: TRADE_CANCEL 원장이 가리키는 철회가 없거나 APPROVED 상태가 아닌 건수. */
    @Query(value = """
            SELECT COUNT(*)
            FROM tbl_gwangsan_ledger l
            LEFT JOIN tbl_trade_cancel c ON c.trade_cancel_id = l.ref_id
            WHERE l.type = 'TRADE_CANCEL'
              AND (c.trade_cancel_id IS NULL OR c.status <> 'APPROVED')
            """, nativeQuery = true)
    long countOrphanTradeCancelLedger();

    /** R5: 철회 원장 환불액과 같은 거래의 완료 원장 이동액이 다른 건수(0광산·음수 포함). */
    @Query(value = """
            SELECT COUNT(DISTINCT c.trade_cancel_id)
            FROM tbl_trade_cancel c
            JOIN tbl_gwangsan_ledger refund ON refund.type = 'TRADE_CANCEL'
                 AND refund.ref_id = c.trade_cancel_id
            JOIN tbl_gwangsan_ledger done ON done.type = 'TRADE_COMPLETE'
                 AND done.ref_id = c.trade_id
                 AND done.member_id = refund.member_id
            WHERE refund.amount <> -done.amount
            """, nativeQuery = true)
    long countCancelAmountMismatches();

    /**
     * R6: 총량 보존 위반 여부(0 또는 1).
     * V15 기준선 테이블에 기록된 과거 탈퇴 회원의 원장을 제외하고,
     * 기준선 밖 회원의 원장 전체 합이 현재 회원 잔액 합과 일치하는지 검사한다.
     * 거래 원장은 양쪽이 모두 기준선 밖이면 합이 0 이고, 기준선 회원과의 거래분은 상대방 행에 남는다.
     */
    @Query(value = """
            SELECT CASE
                WHEN (
                    SELECT COALESCE(SUM(l.amount), 0)
                    FROM tbl_gwangsan_ledger l
                    WHERE NOT EXISTS (
                        SELECT 1 FROM tbl_gwangsan_ledger_orphan_baseline b
                        WHERE b.member_id = l.member_id
                    )
                ) <> (
                    SELECT COALESCE(SUM(d.gwangsan), 0)
                    FROM tbl_member_detail d
                ) THEN 1 ELSE 0
            END
            """, nativeQuery = true)
    long countTotalSupplyViolations();

    /**
     * R7: 원장 형식 위반 건수.
     * 금액 0 은 OPENING_BALANCE / SIGNUP_REWARD / REJOIN_RESTORE / WITHDRAWAL 및
     * 0광산 거래(TRADE_COMPLETE / TRADE_CANCEL)에 한해 허용한다.
     */
    @Query(value = """
            SELECT COUNT(*)
            FROM tbl_gwangsan_ledger
            WHERE (amount = 0 AND type NOT IN (
                      'OPENING_BALANCE', 'SIGNUP_REWARD', 'REJOIN_RESTORE', 'WITHDRAWAL',
                      'TRADE_COMPLETE', 'TRADE_CANCEL'
                  ))
               OR (type <> 'ADMIN_ADJUST' AND ref_id IS NULL)
               OR (type IN ('SIGNUP_REWARD', 'REJOIN_RESTORE', 'WITHDRAWAL') AND ref_id <> member_id)
               OR type NOT IN (
                   'TRADE_COMPLETE', 'TRADE_CANCEL', 'SIGNUP_REWARD',
                   'RECOMMENDER_REWARD', 'ADMIN_ADJUST', 'OPENING_BALANCE',
                   'WITHDRAWAL', 'REJOIN_RESTORE'
               )
            """, nativeQuery = true)
    long countFormatViolations();

    /** 완료 거래 원장(TRADE_COMPLETE)에서 판매자 행의 이동 금액을 읽는다(0광산 포함). V14 이전 거래는 비어 있을 수 있다. */
    @Query(value = """
            SELECT amount
            FROM tbl_gwangsan_ledger
            WHERE type = 'TRADE_COMPLETE' AND ref_id = :tradeCompleteId AND member_id = :sellerId
            """, nativeQuery = true)
    Optional<Integer> findTradeCompleteAmount(@Param("tradeCompleteId") long tradeCompleteId,
                                              @Param("sellerId") long sellerId);
}
