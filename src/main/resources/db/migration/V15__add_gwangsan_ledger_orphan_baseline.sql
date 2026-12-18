-- WITHDRAWAL / REJOIN_RESTORE 원장 유형 도입 기준선.
-- tbl_gwangsan_ledger.type 은 VARCHAR(32) 라 별도 DDL 없이 신규 유형을 저장한다.
-- 이 마이그레이션 이전에 이미 탈퇴해 tbl_member_detail 이 없는 회원의 원장 행은 수정·삭제하지 않고
-- 기준선 테이블에 member_id 만 기록해 총량 대사(R6)에서 과거 고아 원장으로 인한 거짓 경보를 막는다.
CREATE TABLE tbl_gwangsan_ledger_orphan_baseline (
    member_id   BIGINT      NOT NULL PRIMARY KEY,
    recorded_at DATETIME(6) NOT NULL
);

INSERT INTO tbl_gwangsan_ledger_orphan_baseline (member_id, recorded_at)
SELECT DISTINCT l.member_id, NOW(6)
FROM tbl_gwangsan_ledger l
LEFT JOIN tbl_member_detail d ON d.member_id = l.member_id
WHERE d.member_id IS NULL;
