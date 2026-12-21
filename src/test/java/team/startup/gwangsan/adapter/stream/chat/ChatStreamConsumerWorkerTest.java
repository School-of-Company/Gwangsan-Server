package team.startup.gwangsan.adapter.stream.chat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("ChatStreamConsumerWorker 단위 테스트")
class ChatStreamConsumerWorkerTest {

    @Mock
    private ChatStreamRedisAdapter redisAdapter;

    @Mock
    private ChatStreamMessageProcessor processor;

    @Mock
    private ChatStreamProperties props;

    private ChatStreamConsumerWorker worker;

    private final String streamKey = "chat:room:42:messages";
    private final String retryKey = "chat:retry:messages";

    @BeforeEach
    void setUp() {
        when(props.getRetryKey()).thenReturn(retryKey);
        when(props.getBlockMs()).thenReturn(100L);
        when(redisAdapter.getKnownStreamKeys()).thenReturn(Set.of(streamKey));
        when(redisAdapter.getPartitionStreamKeys()).thenReturn(List.of("chat:messages:0", "chat:messages:1"));
        worker = new ChatStreamConsumerWorker(redisAdapter, processor, props);
    }

    @Nested
    @DisplayName("consumeMessages()는")
    class Describe_consumeMessages {

        @Test
        @DisplayName("refreshStreamKeys, ensureGroupExists, readMessages를 호출한다")
        void it_delegates_to_adapter() {
            when(redisAdapter.readMessages(anyString())).thenReturn(null);

            worker.consumeMessages();

            verify(redisAdapter).refreshStreamKeys();
            verify(redisAdapter, atLeastOnce()).ensureGroupExists(anyString());
            verify(redisAdapter, atLeastOnce()).readMessages(anyString());
        }

        @Test
        @DisplayName("record가 있으면 processor.process()를 호출한다")
        void it_calls_processor_when_records_exist() {
            MapRecord<String, String, String> record = MapRecord.create(
                    streamKey,
                    Map.of(
                            "messageId", "999",
                            "roomId", "42",
                            "senderId", "7",
                            "content", "안녕하세요",
                            "messageType", "TEXT"
                    )
            ).withId(RecordId.of("1700000000000-0"));

            when(redisAdapter.readMessages(streamKey)).thenReturn(List.of(record));
            when(redisAdapter.readMessages(retryKey)).thenReturn(null);

            worker.consumeMessages();

            verify(processor).process(eq(streamKey), eq(record), eq(0));
        }

        @Test
        @DisplayName("record가 없으면 processor.process()를 호출하지 않는다")
        void it_skips_processor_when_no_records() {
            when(redisAdapter.readMessages(anyString())).thenReturn(Collections.emptyList());

            worker.consumeMessages();

            verify(processor, never()).process(any(), any(), anyInt());
        }

        @Test
        @DisplayName("attempt 필드가 있으면 파싱하여 processor에 전달한다")
        void it_passes_attempt_to_processor() {
            MapRecord<String, String, String> record = MapRecord.create(
                    streamKey,
                    Map.of(
                            "messageId", "999",
                            "roomId", "42",
                            "senderId", "7",
                            "content", "hello",
                            "attempt", "3"
                    )
            ).withId(RecordId.of("1700000000000-0"));

            when(redisAdapter.readMessages(streamKey)).thenReturn(List.of(record));
            when(redisAdapter.readMessages(retryKey)).thenReturn(null);

            worker.consumeMessages();

            verify(processor).process(eq(streamKey), eq(record), eq(3));
        }
    }

    @Nested
    @DisplayName("consumeMessages()가 retry stream 을 읽으면")
    class Describe_retry_backoff {

        private MapRecord<String, String, String> retryRecord(long addedAtMillis) {
            return MapRecord.create(retryKey, Map.of("messageId", "999", "attempt", "2"))
                    .withId(RecordId.of(addedAtMillis + "-0"));
        }

        @BeforeEach
        void setUp() {
            when(props.getClaimIdleMs()).thenReturn(30_000L);
            when(redisAdapter.readMessages(streamKey)).thenReturn(null);
        }

        @Test
        @DisplayName("claimIdleMs 가 지나지 않은 record 는 처리하지 않고 pending 에 남긴다")
        void it_defers_fresh_retry_record() {
            when(redisAdapter.readMessages(retryKey)).thenReturn(List.of(retryRecord(System.currentTimeMillis())));

            worker.consumeMessages();

            verify(processor, never()).process(any(), any(), anyInt());
        }

        @Test
        @DisplayName("claimIdleMs 가 지난 record 는 attempt 와 함께 처리한다")
        void it_processes_due_retry_record() {
            MapRecord<String, String, String> record = retryRecord(System.currentTimeMillis() - 31_000L);
            when(redisAdapter.readMessages(retryKey)).thenReturn(List.of(record));

            worker.consumeMessages();

            verify(processor).process(eq(retryKey), eq(record), eq(2));
        }
    }

    @Nested
    @DisplayName("consumePartitionMessages()는")
    class Describe_consumePartitionMessages {

        @Test
        @DisplayName("파티션 그룹을 보장하고 XREADGROUP 결과를 각 record의 streamKey로 processor에 위임한다")
        void it_reads_partitions_and_delegates_with_record_stream_key() {
            MapRecord<String, String, String> r1 = MapRecord.create(
                    "chat:messages:0",
                    Map.of("messageId", "101", "roomId", "16", "senderId", "7", "content", "hello")
            ).withId(RecordId.of("1700000000000-0"));
            MapRecord<String, String, String> r2 = MapRecord.create(
                    "chat:messages:1",
                    Map.of("messageId", "102", "roomId", "17", "senderId", "7", "content", "world", "attempt", "2")
            ).withId(RecordId.of("1700000000001-0"));

            when(redisAdapter.readPartitionMessages()).thenReturn(List.of(r1, r2));

            worker.consumePartitionMessages();

            verify(redisAdapter).ensurePartitionGroupsExist();
            verify(redisAdapter).readPartitionMessages();
            verify(processor).process("chat:messages:0", r1, 0);
            verify(processor).process("chat:messages:1", r2, 2);
        }

        @Test
        @DisplayName("한 record 처리 중 예외가 나도 배치의 나머지 record를 계속 처리한다")
        void it_continues_processing_batch_on_single_record_error() {
            MapRecord<String, String, String> r1 = MapRecord.create(
                    "chat:messages:0", Map.of("messageId", "101")
            ).withId(RecordId.of("1700000000000-0"));
            MapRecord<String, String, String> r2 = MapRecord.create(
                    "chat:messages:1", Map.of("messageId", "102")
            ).withId(RecordId.of("1700000000001-0"));

            when(redisAdapter.readPartitionMessages()).thenReturn(List.of(r1, r2));
            doThrow(new RuntimeException("handoff failed")).when(processor).process("chat:messages:0", r1, 0);

            worker.consumePartitionMessages();

            verify(processor).process("chat:messages:1", r2, 0);
        }
    }

    @Nested
    @DisplayName("reclaimPendingMessages()는")
    class Describe_reclaimPendingMessages {

        @Test
        @DisplayName("파티션별 autoClaimIdleRecords와 옛/retry claimIdleRecords 결과를 processor에 위임한다")
        void it_delegates_claimed_records_to_processor() {
            MapRecord<String, String, String> partitionRecord = MapRecord.create(
                    "chat:messages:1",
                    Map.of("messageId", "888", "roomId", "17", "senderId", "7", "content", "partition-reclaim")
            ).withId(RecordId.of("1700000000001-0"));
            MapRecord<String, String, String> legacyRecord = MapRecord.create(
                    streamKey,
                    Map.of(
                            "messageId", "999",
                            "roomId", "42",
                            "senderId", "7",
                            "content", "hello"
                    )
            ).withId(RecordId.of("1700000000000-0"));

            when(redisAdapter.autoClaimIdleRecords("chat:messages:0")).thenReturn(Collections.emptyList());
            when(redisAdapter.autoClaimIdleRecords("chat:messages:1")).thenReturn(List.of(partitionRecord));
            when(redisAdapter.claimIdleRecords(streamKey)).thenReturn(List.of(legacyRecord));
            when(redisAdapter.claimIdleRecords(retryKey)).thenReturn(Collections.emptyList());

            worker.reclaimPendingMessages();

            verify(redisAdapter).ensurePartitionGroupsExist();
            verify(redisAdapter).autoClaimIdleRecords("chat:messages:0");
            verify(redisAdapter).autoClaimIdleRecords("chat:messages:1");
            verify(processor).process(eq("chat:messages:1"), eq(partitionRecord), eq(0));
            verify(processor).process(eq(streamKey), eq(legacyRecord), eq(0));
        }
    }

    @Nested
    @DisplayName("SmartLifecycle은")
    class Describe_lifecycle {

        @Test
        @DisplayName("전용 스레드에서 파티션 소비 루프를 실행하고 stop() 시 종료한다")
        void it_runs_partition_consumer_on_dedicated_thread_and_stops_cleanly() throws Exception {
            CountDownLatch called = new CountDownLatch(1);
            AtomicReference<String> threadName = new AtomicReference<>();
            when(redisAdapter.readPartitionMessages()).thenAnswer(invocation -> {
                threadName.set(Thread.currentThread().getName());
                called.countDown();
                Thread.sleep(50);
                return Collections.emptyList();
            });

            worker.start();
            try {
                assertThat(worker.isRunning()).isTrue();
                assertThat(called.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(threadName.get()).isEqualTo("chat-stream-partition-consumer");
                assertThat(threadName.get()).isNotEqualTo(Thread.currentThread().getName());
            } finally {
                worker.stop();
            }

            assertThat(worker.isRunning()).isFalse();
            verify(redisAdapter).closeBlockingConnection();
        }

        @Test
        @DisplayName("stop()은 처리 중인 배치가 정상 종료되도록 interrupt 없이 먼저 대기한다")
        void it_waits_gracefully_without_interrupting_in_flight_batch() throws Exception {
            CountDownLatch processing = new CountDownLatch(1);
            AtomicReference<Boolean> interruptedDuringProcess = new AtomicReference<>(false);
            MapRecord<String, String, String> record = MapRecord.create(
                    "chat:messages:0", Map.of("messageId", "101")
            ).withId(RecordId.of("1700000000000-0"));

            when(redisAdapter.readPartitionMessages()).thenReturn(List.of(record));
            doAnswer(invocation -> {
                processing.countDown();
                try {
                    Thread.sleep(150);
                } catch (InterruptedException e) {
                    interruptedDuringProcess.set(true);
                    Thread.currentThread().interrupt();
                }
                return null;
            }).when(processor).process("chat:messages:0", record, 0);

            worker.start();
            try {
                assertThat(processing.await(5, TimeUnit.SECONDS)).isTrue();
            } finally {
                worker.stop();
            }

            assertThat(interruptedDuringProcess.get()).isFalse();
            assertThat(worker.isRunning()).isFalse();
            verify(redisAdapter).closeBlockingConnection();
        }
    }
}
