package team.startup.gwangsan.application.member.data;

import java.util.List;
import java.util.Map;

/** 원장 대사 결과. R1 회원별 불일치 상세와 규칙(R1~R7)별 위반 건수를 함께 담는다. */
public record ReconcileResult(
        List<BalanceMismatch> balanceMismatches,
        Map<ReconcileRule, Long> violationCounts
) {
    public long violationCount(ReconcileRule rule) {
        return violationCounts.getOrDefault(rule, 0L);
    }

    public long totalViolations() {
        return violationCounts.values().stream().mapToLong(Long::longValue).sum();
    }

    public boolean hasViolations() {
        return totalViolations() > 0;
    }
}
