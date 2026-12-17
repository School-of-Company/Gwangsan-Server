package team.startup.gwangsan.adapter.scheduler.notification;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import team.startup.gwangsan.application.notification.port.in.RelayChatPushOutboxUseCase;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ChatPushOutboxRelayScheduler 단위 테스트")
class ChatPushOutboxRelaySchedulerTest {

    @Test
    @DisplayName("한 틱 실행 시간이 상한(maxTickDuration)에 도달하면 남은 배치를 다음 주기로 넘긴다")
    void it_stops_when_tick_duration_cap_is_reached() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-18T00:00:00Z"));
        Clock clock = new Clock() {
            @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };
        AtomicInteger calls = new AtomicInteger();
        RelayChatPushOutboxUseCase useCase = batchSize -> {
            calls.incrementAndGet();
            now.set(now.get().plusSeconds(15));
            return batchSize;
        };

        ChatPushOutboxRelayScheduler scheduler = new ChatPushOutboxRelayScheduler(
                useCase, 50, Duration.ofSeconds(30), clock);

        scheduler.relay();

        // 1회차(0s→15s), 2회차(15s→30s) 후 30s 상한 도달로 3회차는 실행하지 않는다.
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("배치 처리 건수가 batchSize 미만이면 즉시 종료한다")
    void it_stops_when_batch_not_full() {
        AtomicInteger calls = new AtomicInteger();
        RelayChatPushOutboxUseCase useCase = batchSize -> {
            calls.incrementAndGet();
            return 3;
        };

        ChatPushOutboxRelayScheduler scheduler = new ChatPushOutboxRelayScheduler(
                useCase, 50, Duration.ofSeconds(30), Clock.systemUTC());

        scheduler.relay();

        assertThat(calls.get()).isEqualTo(1);
    }
}
