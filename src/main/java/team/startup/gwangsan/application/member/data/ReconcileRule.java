package team.startup.gwangsan.application.member.data;

/**
 * 광산 원장 대사 규칙(R1~R7).
 * metricTag 는 Prometheus 게이지 gwangsan_ledger_violations{rule} 라벨 값으로 사용한다.
 */
public enum ReconcileRule {
    BALANCE_MATCHES_LEDGER("balance_matches_ledger"),
    BALANCE_AFTER_CONTINUITY("balance_after_continuity"),
    TRANSFER_ZERO_SUM("transfer_zero_sum"),
    TRADE_LEDGER_BIJECTION("trade_ledger_bijection"),
    CANCEL_AMOUNT_MATCHES_COMPLETE("cancel_amount_matches_complete"),
    TOTAL_SUPPLY_CONSERVATION("total_supply_conservation"),
    LEDGER_FORMAT_VALID("ledger_format_valid");

    private final String metricTag;

    ReconcileRule(String metricTag) {
        this.metricTag = metricTag;
    }

    public String metricTag() {
        return metricTag;
    }
}
