package team.startup.gwangsan.adapter.persistence.member;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * V15 마이그레이션 이전 탈퇴로 tbl_member_detail 이 없는 과거 고아 원장 회원 ID 기준선.
 * 스키마는 V15__add_gwangsan_ledger_orphan_baseline.sql 과 같다.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "tbl_gwangsan_ledger_orphan_baseline")
public class GwangsanLedgerOrphanBaselineJpaEntity {

    @Id
    @Column(name = "member_id", nullable = false, updatable = false)
    private Long memberId;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private LocalDateTime recordedAt;

    public static GwangsanLedgerOrphanBaselineJpaEntity of(long memberId) {
        GwangsanLedgerOrphanBaselineJpaEntity entity = new GwangsanLedgerOrphanBaselineJpaEntity();
        entity.memberId = memberId;
        entity.recordedAt = LocalDateTime.now();
        return entity;
    }
}
