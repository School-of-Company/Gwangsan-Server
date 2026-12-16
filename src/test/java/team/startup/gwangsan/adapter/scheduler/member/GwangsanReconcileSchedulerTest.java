package team.startup.gwangsan.adapter.scheduler.member;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import team.startup.gwangsan.application.member.data.BalanceMismatch;
import team.startup.gwangsan.application.member.data.ReconcileResult;
import team.startup.gwangsan.application.member.data.ReconcileRule;
import team.startup.gwangsan.application.member.port.in.ReconcileGwangsanUseCase;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("GwangsanReconcileScheduler 단위 테스트")
class GwangsanReconcileSchedulerTest {

    @Test
    @DisplayName("기동 시 타임스탬프를 기동 시각으로 초기화하고, ApplicationReadyEvent 에서 비동기로 대사를 실행해 게이지를 채운다")
    void it_initializes_timestamp_at_startup_and_runs_reconcile_async_on_ready() {
        ReconcileGwangsanUseCase useCase = mock(ReconcileGwangsanUseCase.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        MutableClock clock = new MutableClock(Instant.ofEpochSecond(1_700_000_000L));
        List<Runnable> queued = new ArrayList<>();
        GwangsanReconcileScheduler scheduler = new GwangsanReconcileScheduler(useCase, registry, clock, queued::add);

        Gauge timestampGauge = registry.find("gwangsan.ledger.reconcile.timestamp.seconds").gauge();
        assertThat(timestampGauge).isNotNull();
        assertThat(timestampGauge.value()).isEqualTo(1_700_000_000.0);

        Map<ReconcileRule, Long> counts = new EnumMap<>(ReconcileRule.class);
        for (ReconcileRule rule : ReconcileRule.values()) {
            counts.put(rule, 0L);
        }
        counts.put(ReconcileRule.BALANCE_MATCHES_LEDGER, 2L);
        counts.put(ReconcileRule.LEDGER_FORMAT_VALID, 3L);
        when(useCase.execute()).thenReturn(new ReconcileResult(
                List.of(new BalanceMismatch(1L, 100, 90), new BalanceMismatch(2L, 200, 190)),
                counts));

        // 기동 완료 이벤트는 비동기 실행기에 위임만 하고 즉시 반환한다.
        scheduler.onApplicationReady();
        assertThat(queued).hasSize(1);
        assertThat(registry.find("gwangsan.ledger.violations")
                .tag("rule", ReconcileRule.BALANCE_MATCHES_LEDGER.metricTag()).gauge().value()).isEqualTo(0.0);

        clock.set(Instant.ofEpochSecond(1_700_000_010L));
        queued.get(0).run();

        assertThat(timestampGauge.value()).isEqualTo(1_700_000_010.0);
        assertThat(registry.find("gwangsan.ledger.violations")
                .tag("rule", ReconcileRule.BALANCE_MATCHES_LEDGER.metricTag()).gauge().value()).isEqualTo(2.0);
        assertThat(registry.find("gwangsan.ledger.violations")
                .tag("rule", ReconcileRule.LEDGER_FORMAT_VALID.metricTag()).gauge().value()).isEqualTo(3.0);
        assertThat(registry.find("gwangsan.ledger.violations")
                .tag("rule", ReconcileRule.TRANSFER_ZERO_SUM.metricTag()).gauge().value()).isEqualTo(0.0);
    }

    @Test
    @DisplayName("기동 시 대사가 실패해도 예외가 전파되지 않고 타임스탬프는 기동 시각에 머문다")
    void it_does_not_fail_startup_or_advance_timestamp_on_failure() {
        ReconcileGwangsanUseCase useCase = mock(ReconcileGwangsanUseCase.class);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        MutableClock clock = new MutableClock(Instant.ofEpochSecond(1_700_000_000L));
        GwangsanReconcileScheduler scheduler = new GwangsanReconcileScheduler(useCase, registry, clock, Runnable::run);
        when(useCase.execute()).thenThrow(new IllegalStateException("DB 오류"));

        clock.set(Instant.ofEpochSecond(1_700_000_060L));
        assertThatCode(scheduler::onApplicationReady).doesNotThrowAnyException();

        Gauge timestampGauge = registry.find("gwangsan.ledger.reconcile.timestamp.seconds").gauge();
        assertThat(timestampGauge).isNotNull();
        assertThat(timestampGauge.value()).isEqualTo(1_700_000_000.0);
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        private MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void set(Instant instant) {
            current.set(instant);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
