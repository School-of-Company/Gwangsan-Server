package team.startup.gwangsan.adapter.scheduler.member;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import team.startup.gwangsan.application.member.data.BalanceMismatch;
import team.startup.gwangsan.application.member.data.ReconcileResult;
import team.startup.gwangsan.application.member.data.ReconcileRule;
import team.startup.gwangsan.application.member.port.in.ReconcileGwangsanUseCase;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("GwangsanReconcileScheduler 단위 테스트")
class GwangsanReconcileSchedulerTest {

    @Test
    @DisplayName("대사가 성공하면 규칙별 위반 게이지와 마지막 실행 시각 게이지를 갱신한다")
    void it_updates_violation_and_timestamp_gauges_on_success() {
        ReconcileGwangsanUseCase useCase = mock(ReconcileGwangsanUseCase.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        GwangsanReconcileScheduler scheduler = new GwangsanReconcileScheduler(useCase, registry);

        Gauge timestampGauge = registry.find("gwangsan.ledger.reconcile.timestamp.seconds").gauge();
        assertThat(timestampGauge).isNotNull();
        assertThat(timestampGauge.value()).isNaN();

        Map<ReconcileRule, Long> counts = new EnumMap<>(ReconcileRule.class);
        for (ReconcileRule rule : ReconcileRule.values()) {
            counts.put(rule, 0L);
        }
        counts.put(ReconcileRule.BALANCE_MATCHES_LEDGER, 2L);
        counts.put(ReconcileRule.LEDGER_FORMAT_VALID, 3L);
        when(useCase.execute()).thenReturn(new ReconcileResult(
                List.of(new BalanceMismatch(1L, 100, 90), new BalanceMismatch(2L, 200, 190)),
                counts));

        scheduler.reconcile();

        assertThat(timestampGauge.value()).isGreaterThan(0.0);
        assertThat(registry.find("gwangsan.ledger.violations")
                .tag("rule", ReconcileRule.BALANCE_MATCHES_LEDGER.metricTag()).gauge().value()).isEqualTo(2.0);
        assertThat(registry.find("gwangsan.ledger.violations")
                .tag("rule", ReconcileRule.LEDGER_FORMAT_VALID.metricTag()).gauge().value()).isEqualTo(3.0);
        assertThat(registry.find("gwangsan.ledger.violations")
                .tag("rule", ReconcileRule.TRANSFER_ZERO_SUM.metricTag()).gauge().value()).isEqualTo(0.0);
    }

    @Test
    @DisplayName("대사 중 예외가 나면 마지막 실행 시각 게이지를 갱신하지 않는다")
    void it_does_not_update_timestamp_on_failure() {
        ReconcileGwangsanUseCase useCase = mock(ReconcileGwangsanUseCase.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        GwangsanReconcileScheduler scheduler = new GwangsanReconcileScheduler(useCase, registry);
        when(useCase.execute()).thenThrow(new IllegalStateException("DB 오류"));

        scheduler.reconcile();

        Gauge timestampGauge = registry.find("gwangsan.ledger.reconcile.timestamp.seconds").gauge();
        assertThat(timestampGauge).isNotNull();
        assertThat(timestampGauge.value()).isNaN();
    }
}
