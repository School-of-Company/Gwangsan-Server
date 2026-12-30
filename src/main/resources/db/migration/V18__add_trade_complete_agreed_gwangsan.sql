-- 거래 완료 요청 시점에 양측이 동의한 광산. 확정 시 이 금액을 옮긴다. 이전 요청은 NULL(현재 상품 가격 사용).
ALTER TABLE tbl_trade_complete ADD COLUMN agreed_gwangsan INT NULL;
