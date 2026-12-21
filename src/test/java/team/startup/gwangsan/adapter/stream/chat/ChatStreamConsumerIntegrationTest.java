package team.startup.gwangsan.adapter.stream.chat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.api.OpenTelemetry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import com.google.gson.Gson;
import team.startup.gwangsan.application.chat.data.SaveChatMessageCommand;
import team.startup.gwangsan.application.chat.port.in.SaveChatMessageUseCase;
import team.startup.gwangsan.domain.chat.model.MessageType;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@Testcontainers
@DisplayName("ChatStreamConsumerWorker 통합 테스트")
class ChatStreamConsumerIntegrationTest {

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>(
            DockerImageName.parse("redis:7-alpine")
    ).withExposedPorts(6379);

    @Mock
    private SaveChatMessageUseCase saveChatMessageUseCase;

    private StringRedisTemplate redisTemplate;
    private LettuceConnectionFactory connectionFactory;
    private ChatStreamRedisAdapter adapter;
    private ChatStreamConsumerWorker worker;
    private ChatStreamProperties props;

    private static final String STREAM_KEY = "chat:room:1:messages";
    private static final String RETRY_KEY = "chat:retry:messages";
    private static final String DLQ_KEY = "chat:dlq:messages";

    @BeforeEach
    void setUp() {
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(
                redis.getHost(), redis.getMappedPort(6379)
        );
        connectionFactory = new LettuceConnectionFactory(config);
        connectionFactory.afterPropertiesSet();

        redisTemplate = new StringRedisTemplate();
        redisTemplate.setConnectionFactory(connectionFactory);
        redisTemplate.afterPropertiesSet();

        props = new ChatStreamProperties();
        props.setGroup("chat-message-persistors");
        props.setBatchSize(10);
        props.setBlockMs(100);
        props.setClaimIdleMs(30000);
        props.setRetryMax(5);
        props.setRetryKey(RETRY_KEY);
        props.setDlqKey(DLQ_KEY);

        Gson gson = new Gson();
        adapter = new ChatStreamRedisAdapter(redisTemplate, props, gson);
        adapter.init();

        ChatStreamMessageProcessor processor = new ChatStreamMessageProcessor(saveChatMessageUseCase, adapter, props, gson, new ChatStreamTelemetry(OpenTelemetry.noop(), new SimpleMeterRegistry()));
        worker = new ChatStreamConsumerWorker(adapter, processor, props);
    }

    @AfterEach
    void tearDown() {
        worker.stop();
        adapter.closeBlockingConnection();
        try (var connection = connectionFactory.getConnection()) {
            connection.serverCommands().flushDb();
        }
        connectionFactory.destroy();
    }

    @Test
    @DisplayName("stream에 메시지 발행 후 consumeMessages() 호출 시 서비스가 호출된다")
    void it_calls_service_from_stream() {
        redisTemplate.opsForStream().add(
                StreamRecords.newRecord()
                        .in(STREAM_KEY)
                        .ofMap(Map.of(
                                "messageId", "123456789",
                                "roomId", "1",
                                "senderId", "2",
                                "content", "통합 테스트 메시지",
                                "messageType", "TEXT",
                                "createdAt", "1700000000000"
                        ))
        );

        worker.consumeMessages();

        verify(saveChatMessageUseCase).execute(argThat(command -> matches(command, "통합 테스트 메시지", null)));
    }

    @Test
    @DisplayName("roomId 없는 메시지는 DLQ로 이동하고 서비스가 호출되지 않는다")
    void it_sends_invalid_message_to_dlq() {
        redisTemplate.opsForStream().add(
                StreamRecords.newRecord()
                        .in(STREAM_KEY)
                        .ofMap(Map.of(
                                "messageId", "123456789",
                                "senderId", "2",
                                "content", "roomId 없음"
                        ))
        );

        worker.consumeMessages();

        verifyNoInteractions(saveChatMessageUseCase);

        List<MapRecord<String, String, String>> dlqEntries =
                redisTemplate.<String, String>opsForStream().range(DLQ_KEY, Range.unbounded());
        assertThat(dlqEntries).isNotEmpty();
    }

    @Test
    @DisplayName("서비스 호출 실패 시 retry stream으로 이동한다")
    void it_sends_to_retry_on_service_failure() {
        doThrow(new RuntimeException("DB 오류"))
                .when(saveChatMessageUseCase).execute(any());

        redisTemplate.opsForStream().add(
                StreamRecords.newRecord()
                        .in(STREAM_KEY)
                        .ofMap(Map.of(
                                "messageId", "123456789",
                                "roomId", "1",
                                "senderId", "2",
                                "content", "저장 실패 메시지",
                                "messageType", "TEXT",
                                "createdAt", "1700000000000"
                        ))
        );

        worker.consumeMessages();

        List<MapRecord<String, String, String>> retryEntries =
                redisTemplate.<String, String>opsForStream().range(RETRY_KEY, Range.unbounded());
        assertThat(retryEntries).isNotEmpty();

        MapRecord<String, String, String> retryRecord = retryEntries.get(0);
        assertThat(retryRecord.getValue().get("content")).isEqualTo("저장 실패 메시지");
        assertThat(retryRecord.getValue().get("attempt")).isEqualTo("1");
    }

    @Test
    @DisplayName("retry record 는 claimIdleMs 전에는 재시도하지 않고, idle 이 지나면 reclaim 이 재시도한다")
    void it_waits_claim_idle_before_retrying() {
        doThrow(new RuntimeException("DB 오류")).doReturn(null)
                .when(saveChatMessageUseCase).execute(any());
        redisTemplate.opsForStream().add(StreamRecords.newRecord().in(STREAM_KEY).ofMap(textMessage()));

        worker.consumeMessages(); // 원본 실패 → retry stream
        worker.consumeMessages(); // retry record 를 읽지만 아직 이르므로 pending 에 남긴다

        verify(saveChatMessageUseCase, times(1)).execute(any());
        assertThat(redisTemplate.opsForStream().pending(RETRY_KEY, "chat-message-persistors").getTotalPendingMessages())
                .isEqualTo(1);

        props.setClaimIdleMs(0); // idle 시간이 지난 상황
        worker.reclaimPendingMessages();

        verify(saveChatMessageUseCase, times(2)).execute(any());
        assertThat(redisTemplate.opsForStream().pending(RETRY_KEY, "chat-message-persistors").getTotalPendingMessages())
                .isZero();
        assertThat(redisTemplate.opsForStream().size(DLQ_KEY)).isZero();
    }

    @Test
    @DisplayName("retry 를 소진한 record 의 DLQ 항목은 처음 방 stream 위치와 예외 타입을 남긴다")
    void it_keeps_original_location_and_error_type_in_dlq() {
        props.setClaimIdleMs(0);
        doThrow(new IllegalStateException()).when(saveChatMessageUseCase).execute(any());
        Map<String, String> retryFields = new HashMap<>(textMessage());
        retryFields.put("attempt", "5");
        retryFields.put("originalStreamKey", STREAM_KEY);
        retryFields.put("originalStreamId", "1700000000000-0");
        redisTemplate.opsForStream().add(StreamRecords.newRecord().in(RETRY_KEY).ofMap(retryFields));

        worker.consumeMessages();

        List<MapRecord<String, String, String>> dlq =
                redisTemplate.<String, String>opsForStream().range(DLQ_KEY, Range.unbounded());
        assertThat(dlq).hasSize(1);
        assertThat(dlq.get(0).getValue())
                .containsEntry("originalStreamKey", STREAM_KEY)
                .containsEntry("originalStreamId", "1700000000000-0")
                .containsEntry("errorMessage", "java.lang.IllegalStateException: null");
    }

    private Map<String, String> textMessage() {
        return Map.of(
                "messageId", "123456789",
                "roomId", "1",
                "senderId", "2",
                "content", "재시도 메시지",
                "messageType", "TEXT",
                "createdAt", "1700000000000");
    }

    @Test
    @DisplayName("imageIds 필드가 있으면 파싱되어 서비스에 전달된다")
    void it_passes_image_ids_to_service() {
        redisTemplate.opsForStream().add(
                StreamRecords.newRecord()
                        .in(STREAM_KEY)
                        .ofMap(Map.of(
                                "messageId", "123456789",
                                "roomId", "1",
                                "senderId", "2",
                                "content", "이미지 메시지",
                                "messageType", "TEXT",
                                "imageIds", "[10,20,30]",
                                "createdAt", "1700000000000"
                        ))
        );

        worker.consumeMessages();

        verify(saveChatMessageUseCase).execute(argThat(command -> matches(command, "이미지 메시지", List.of(10L, 20L, 30L))));
    }

    @Test
    @DisplayName("여러 메시지를 순서대로 처리한다")
    void it_processes_multiple_messages_in_order() {
        for (int i = 1; i <= 3; i++) {
            redisTemplate.opsForStream().add(
                    StreamRecords.newRecord()
                            .in(STREAM_KEY)
                            .ofMap(Map.of(
                                    "messageId", String.valueOf(100 + i),
                                    "roomId", "1",
                                    "senderId", "2",
                                    "content", "메시지 " + i,
                                    "messageType", "TEXT",
                                    "createdAt", "1700000000000"
                            ))
            );
        }

        worker.consumeMessages();

        verify(saveChatMessageUseCase, times(3)).execute(argThat(command -> command.imageIds() == null && command.createdAt() != null));
    }

    @Test
    @DisplayName("고정 파티션 16개에 MKSTREAM 으로 그룹을 만들고 한 번의 XREADGROUP 으로 여러 파티션 메시지를 읽는다")
    void it_creates_partition_groups_with_mkstream_and_reads_across_partitions() {
        worker.consumePartitionMessages(); // 빈 Redis 에서 16개 파티션 키 + 그룹을 MKSTREAM 으로 생성

        for (int p = 0; p < props.getPartitionCount(); p++) {
            String key = props.partitionKey(p);
            assertThat(redisTemplate.hasKey(key)).isTrue();
            assertThat(redisTemplate.opsForStream().groups(key))
                    .anyMatch(g -> props.getGroup().equals(g.groupName()));
        }

        String p1 = props.partitionKeyForRoom(1L);   // chat:messages:1
        String p3 = props.partitionKeyForRoom(35L);  // chat:messages:3
        assertThat(p1).isEqualTo("chat:messages:1");
        assertThat(p3).isEqualTo("chat:messages:3");

        redisTemplate.opsForStream().add(StreamRecords.newRecord().in(p1).ofMap(Map.of(
                "messageId", "501", "roomId", "1", "senderId", "2", "content", "파티션1-A",
                "messageType", "TEXT", "createdAt", "1700000000000")));
        redisTemplate.opsForStream().add(StreamRecords.newRecord().in(p1).ofMap(Map.of(
                "messageId", "502", "roomId", "17", "senderId", "2", "content", "파티션1-B",
                "messageType", "TEXT", "createdAt", "1700000000001")));
        redisTemplate.opsForStream().add(StreamRecords.newRecord().in(p3).ofMap(Map.of(
                "messageId", "503", "roomId", "35", "senderId", "2", "content", "파티션3-A",
                "messageType", "TEXT", "createdAt", "1700000000002")));

        worker.consumePartitionMessages();

        verify(saveChatMessageUseCase).execute(argThat(c -> c.messageId().equals(501L) && c.roomId().equals(1L)));
        verify(saveChatMessageUseCase).execute(argThat(c -> c.messageId().equals(502L) && c.roomId().equals(17L)));
        verify(saveChatMessageUseCase).execute(argThat(c -> c.messageId().equals(503L) && c.roomId().equals(35L)));
        assertThat(redisTemplate.opsForStream().pending(p1, props.getGroup()).getTotalPendingMessages()).isZero();
        assertThat(redisTemplate.opsForStream().pending(p3, props.getGroup()).getTotalPendingMessages()).isZero();
    }

    @Test
    @DisplayName("파티션 스트림의 idle pending 항목을 XAUTOCLAIM 으로 회수해 재처리한다")
    void it_auto_claims_idle_pending_records_from_partitions() {
        worker.consumePartitionMessages(); // MKSTREAM 그룹 생성
        String partitionKey = props.partitionKeyForRoom(35L);
        redisTemplate.opsForStream().add(StreamRecords.newRecord().in(partitionKey).ofMap(Map.of(
                "messageId", "601", "roomId", "35", "senderId", "2", "content", "미ACK 메시지",
                "messageType", "TEXT", "createdAt", "1700000000000")));

        // 다른 컨슈머가 읽고 ACK 없이 중단된 상황을 만든다
        redisTemplate.opsForStream().read(
                Consumer.from(props.getGroup(), "crashed-consumer"),
                StreamReadOptions.empty().count(10),
                StreamOffset.create(partitionKey, ReadOffset.lastConsumed()));
        assertThat(redisTemplate.opsForStream().pending(partitionKey, props.getGroup()).getTotalPendingMessages())
                .isEqualTo(1);

        props.setClaimIdleMs(0);
        worker.reclaimPendingMessages();

        verify(saveChatMessageUseCase).execute(argThat(c -> c.messageId().equals(601L) && c.roomId().equals(35L)));
        assertThat(redisTemplate.opsForStream().pending(partitionKey, props.getGroup()).getTotalPendingMessages())
                .isZero();
    }

    @Test
    @DisplayName("파티션 스트림에서 실패한 record 의 retry·DLQ 는 파티션 originalStreamKey 를 보존한다")
    void it_preserves_partition_key_in_retry_and_dlq() {
        props.setRetryMax(1);
        props.setClaimIdleMs(0);
        doThrow(new IllegalStateException("transient")).when(saveChatMessageUseCase).execute(any());

        worker.consumePartitionMessages(); // MKSTREAM 그룹 생성
        String partitionKey = props.partitionKeyForRoom(5L);
        redisTemplate.opsForStream().add(StreamRecords.newRecord().in(partitionKey).ofMap(Map.of(
                "messageId", "701", "roomId", "5", "senderId", "2", "content", "파티션 실패",
                "messageType", "TEXT", "createdAt", "1700000000000")));

        worker.consumePartitionMessages(); // attempt=0 실패 → retry stream
        List<MapRecord<String, String, String>> retryEntries =
                redisTemplate.<String, String>opsForStream().range(RETRY_KEY, Range.unbounded());
        assertThat(retryEntries).hasSize(1);
        assertThat(retryEntries.getFirst().getValue())
                .containsEntry("originalStreamKey", partitionKey)
                .containsEntry("attempt", "1");

        worker.consumeMessages(); // retry stream 에서 attempt=1 실패 → retryMax 도달 → DLQ
        List<MapRecord<String, String, String>> dlqEntries =
                redisTemplate.<String, String>opsForStream().range(DLQ_KEY, Range.unbounded());
        assertThat(dlqEntries).hasSize(1);
        assertThat(dlqEntries.getFirst().getValue())
                .containsEntry("originalStreamKey", partitionKey);
    }

    @Test
    @DisplayName("전용 스레드가 XREADGROUP BLOCK 대기 중이어도 옛 경로 소비와 재처리가 멈추지 않고, 새 파티션 메시지도 즉시 소비한다")
    void it_does_not_block_legacy_or_reclaim_while_partition_block_read_is_waiting() throws Exception {
        props.setBlockMs(1000);
        worker.start();
        try {
            // 전용 스레드가 MKSTREAM 및 첫 BLOCK 대기에 진입할 시간을 잠시 준다
            Thread.sleep(150);

            redisTemplate.opsForStream().add(StreamRecords.newRecord().in(STREAM_KEY).ofMap(Map.of(
                    "messageId", "801", "roomId", "1", "senderId", "2", "content", "옛 경로 메시지",
                    "messageType", "TEXT", "createdAt", "1700000000000")));

            long startNanos = System.nanoTime();
            worker.consumeMessages();
            worker.reclaimPendingMessages();
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;

            assertThat(elapsedMs).isLessThan(700L);
            verify(saveChatMessageUseCase).execute(argThat(c -> c.messageId().equals(801L)));

            // BLOCK 대기 중인 파티션 소비자가 새 메시지를 즉시 깨어나 소비하는지 확인
            String partitionKey = props.partitionKeyForRoom(2L);
            redisTemplate.opsForStream().add(StreamRecords.newRecord().in(partitionKey).ofMap(Map.of(
                    "messageId", "802", "roomId", "2", "senderId", "2", "content", "파티션 실시간 메시지",
                    "messageType", "TEXT", "createdAt", "1700000000000")));

            verify(saveChatMessageUseCase, timeout(2000)).execute(argThat(c -> c.messageId().equals(802L)));
        } finally {
            worker.stop();
        }
        assertThat(worker.isRunning()).isFalse();
    }

    @Test
    @DisplayName("BLOCK 소비 루프와 XAUTOCLAIM 반복 호출 시 TCP 연결을 매 주기 새로 열지 않는다")
    void it_reuses_connection_during_block_consume_loop_and_auto_claim() throws Exception {
        props.setBlockMs(100);
        worker.consumePartitionMessages(); // 초기 그룹 생성 및 연결 워밍업

        long beforeBlock = totalConnectionsReceived();
        worker.start();
        try {
            Thread.sleep(1200); // blockMs=100ms 기준 ~10회 이상 XREADGROUP BLOCK 반복
        } finally {
            worker.stop();
        }
        long afterBlock = totalConnectionsReceived();
        long blockDelta = afterBlock - beforeBlock;

        long beforeAutoClaim = totalConnectionsReceived();
        for (int i = 0; i < 3; i++) {
            worker.reclaimPendingMessages(); // 16 파티션 * 3회 = 48회 XAUTOCLAIM
        }
        long afterAutoClaim = totalConnectionsReceived();
        long autoClaimDelta = afterAutoClaim - beforeAutoClaim;

        assertThat(blockDelta).as("BLOCK 소비 루프 중 신규 Redis 연결 증가량").isZero();
        assertThat(autoClaimDelta).as("XAUTOCLAIM 반복 호출 중 신규 Redis 연결 증가량").isZero();
    }

    private long totalConnectionsReceived() {
        var info = redisTemplate.getRequiredConnectionFactory().getConnection().serverCommands().info("stats");
        assertThat(info).isNotNull();
        return Long.parseLong(info.getProperty("total_connections_received"));
    }

    private static boolean matches(SaveChatMessageCommand command, String content, List<Long> imageIds) {
        return command.messageId().equals(123456789L) && command.roomId().equals(1L) && command.senderId().equals(2L)
                && content.equals(command.content()) && java.util.Objects.equals(imageIds, command.imageIds())
                && command.messageType() == MessageType.TEXT && command.createdAt() != null;
    }
}
