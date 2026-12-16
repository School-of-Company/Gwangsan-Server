package team.startup.gwangsan.adapter.scheduler.member;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import team.startup.gwangsan.application.member.data.BalanceMismatch;
import team.startup.gwangsan.application.member.data.ReconcileResult;
import team.startup.gwangsan.application.member.data.ReconcileRule;
import team.startup.gwangsan.application.member.port.in.ReconcileGwangsanUseCase;

import java.time.Clock;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 광산 원장 일일 대사 스케줄러.
 * 읽기 전용이라 다중 인스턴스 중복 실행은 무해하다.
 * 규칙별 위반 건수(gwangsan_ledger_violations{rule})와 마지막 정상 실행 시각
 * (gwangsan_ledger_reconcile_timestamp_seconds)을 Micrometer 게이지로 노출한다.
 * 타임스탬프는 기동 시각으로 초기화해 재시작 후 25시간 내 한 번도 성공하지 못하면 알림이 발화하고,
 * 기동 완료(ApplicationReadyEvent) 시 비동기로 1회 대사를 실행해 위반 게이지를 채운다.
 */
@Slf4j
@Component
public class GwangsanReconcileScheduler {

    private final ReconcileGwangsanUseCase reconcileGwangsanUseCase;
    private final Clock clock;
    private final Executor startupExecutor;
    private final Map<ReconcileRule, AtomicLong> violationGauges = new EnumMap<>(ReconcileRule.class);
    private volatile double lastSuccessTimestampSeconds;

    @Autowired
    public GwangsanReconcileScheduler(ReconcileGwangsanUseCase reconcileGwangsanUseCase, MeterRegistry registry) {
        this(reconcileGwangsanUseCase, registry, Clock.systemUTC(), CompletableFuture::runAsync);
    }

    GwangsanReconcileScheduler(ReconcileGwangsanUseCase reconcileGwangsanUseCase,
                               MeterRegistry registry,
                               Clock clock,
                               Executor startupExecutor) {
        this.reconcileGwangsanUseCase = reconcileGwangsanUseCase;
        this.clock = clock;
        this.startupExecutor = startupExecutor;
        this.lastSuccessTimestampSeconds = clock.millis() / 1000.0;
        for (ReconcileRule rule : ReconcileRule.values()) {
            AtomicLong holder = new AtomicLong(0);
            violationGauges.put(rule, holder);
            Gauge.builder("gwangsan.ledger.violations", holder, AtomicLong::get)
                    .tag("rule", rule.metricTag())
                    .strongReference(true)
                    .register(registry);
        }
        Gauge.builder("gwangsan.ledger.reconcile.timestamp.seconds", this, s -> s.lastSuccessTimestampSeconds)
                .strongReference(true)
                .register(registry);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            startupExecutor.execute(this::reconcile);
        } catch (Exception e) {
            log.error("[LEDGER-RECONCILE] 기동 시 비동기 대사 예약 실패", e);
        }
    }

    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
    public void reconcile() {
        try {
            ReconcileResult result = reconcileGwangsanUseCase.execute();
            for (ReconcileRule rule : ReconcileRule.values()) {
                violationGauges.get(rule).set(result.violationCount(rule));
            }
            lastSuccessTimestampSeconds = clock.millis() / 1000.0;

            if (!result.hasViolations()) {
                log.info("[LEDGER-RECONCILE] 모든 원장 대사 규칙({}개)을 통과했습니다", ReconcileRule.values().length);
                return;
            }
            for (BalanceMismatch m : result.balanceMismatches()) {
                log.error("[LEDGER-MISMATCH] memberId={} balance={} ledgerSum={}", m.memberId(), m.balance(), m.ledgerSum());
            }
            for (ReconcileRule rule : ReconcileRule.values()) {
                long count = result.violationCount(rule);
                if (count > 0) {
                    log.error("[LEDGER-VIOLATION] rule={} count={}", rule.metricTag(), count);
                }
            }
        } catch (Exception e) {
            log.error("[LEDGER-RECONCILE] 대사 중 오류 발생", e);
        }
    }
}
