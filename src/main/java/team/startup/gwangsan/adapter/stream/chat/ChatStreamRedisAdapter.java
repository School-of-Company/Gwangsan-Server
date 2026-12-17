package team.startup.gwangsan.adapter.stream.chat;

import com.google.gson.Gson;
import io.lettuce.core.StreamMessage;
import io.lettuce.core.XAutoClaimArgs;
import io.lettuce.core.api.async.RedisStreamAsyncCommands;
import io.lettuce.core.models.stream.ClaimedMessages;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
@RequiredArgsConstructor
public class ChatStreamRedisAdapter {

    // 전환 1단계(#491): 옛 방별 스트림(chat:room:*:messages)은 채팅 서버 XADD 전환 완료 후
    // 모든 옛 스트림의 consumer group lag·PENDING 이 0 이 확인되면 SCAN 경로와 함께 제거한다.
    private static final String STREAM_KEY_PATTERN = "chat:room:*:messages";
    private static final int AUTO_CLAIM_BATCH_SIZE = 100;
    private static final String ZERO_CURSOR = "0-0";

    private final StringRedisTemplate redisTemplate;
    private final ChatStreamProperties props;
    private final Gson gson;
    private String consumerName;
    private final Set<String> knownStreamKeys = ConcurrentHashMap.newKeySet();
    private final Set<String> initializedGroups = ConcurrentHashMap.newKeySet();
    private final Set<String> initializedPartitionGroups = ConcurrentHashMap.newKeySet();
    // 풀 없는 LettuceConnectionFactory 에서 XREADGROUP BLOCK 호출마다 전용 TCP 연결이 새로 열리고 닫히는 것을
    // 막기 위해 파티션 소비 전용 장기 연결 하나를 유지한다.
    private final Object blockingConnectionLock = new Object();
    private volatile RedisConnection blockingConnection;

    @PreDestroy
    public void destroy() {
        closeBlockingConnection();
    }

    public void closeBlockingConnection() {
        RedisConnection conn;
        synchronized (blockingConnectionLock) {
            conn = blockingConnection;
            blockingConnection = null;
        }
        if (conn != null) {
            try {
                conn.close();
            } catch (Exception e) {
                log.debug("[ChatStream] Failed to close blocking Redis connection: {}", e.getMessage());
            }
        }
    }

    private RedisConnection getOrCreateBlockingConnection() {
        synchronized (blockingConnectionLock) {
            if (blockingConnection == null || blockingConnection.isClosed()) {
                blockingConnection = redisTemplate.getRequiredConnectionFactory().getConnection();
            }
            return blockingConnection;
        }
    }

    @PostConstruct
    public void init() {
        String instanceId = System.getenv("INSTANCE_ID");
        if (instanceId != null && !instanceId.isBlank()) {
            consumerName = instanceId;
        } else {
            try {
                consumerName = InetAddress.getLocalHost().getHostName();
            } catch (UnknownHostException e) {
                consumerName = "consumer-" + UUID.randomUUID().toString().substring(0, 8);
            }
        }
    }

    public void refreshStreamKeys() {
        ScanOptions options = ScanOptions.scanOptions()
                .match(STREAM_KEY_PATTERN)
                .count(100)
                .build();
        Set<String> freshKeys = ConcurrentHashMap.newKeySet();
        try (Cursor<String> cursor = redisTemplate.scan(options)) {
            cursor.forEachRemaining(freshKeys::add);
        } catch (Exception e) {
            log.error("[ChatStream] Failed to scan stream keys: {}", e.getMessage());
            return;
        }
        knownStreamKeys.retainAll(freshKeys);
        knownStreamKeys.addAll(freshKeys);
        initializedGroups.retainAll(freshKeys);
    }

    public Set<String> getKnownStreamKeys() {
        return Collections.unmodifiableSet(knownStreamKeys);
    }

    public List<String> getPartitionStreamKeys() {
        return props.partitionKeys();
    }

    /**
     * 고정 파티션 스트림(chat:messages:{0..N-1})에 consumer group 을 MKSTREAM 으로 미리 만든다.
     * XREADGROUP 은 나열된 스트림 중 하나라도 키·그룹이 없으면 NOGROUP 으로 실패하므로 MKSTREAM 이 필요하다.
     */
    public void ensurePartitionGroupsExist() {
        for (String partitionKey : getPartitionStreamKeys()) {
            ensureGroupExists(partitionKey, true, initializedPartitionGroups);
        }
    }

    public void ensureGroupExists(String streamKey) {
        ensureGroupExists(streamKey, false, initializedGroups);
    }

    private void ensureGroupExists(String streamKey, boolean mkStream, Set<String> cache) {
        if (cache.contains(streamKey)) return;
        try {
            if (mkStream) {
                byte[] rawKey = serialize(streamKey);
                redisTemplate.execute((RedisCallback<String>) connection ->
                        connection.streamCommands().xGroupCreate(rawKey, props.getGroup(), ReadOffset.from("0"), true));
            } else {
                streamOps().createGroup(streamKey, ReadOffset.from("0"), props.getGroup());
            }
            cache.add(streamKey);
        } catch (Exception e) {
            // 이미 존재하는 경우에만 완료로 표시한다. 진짜 실패까지 완료로 두면 그 스트림은
            // 이후 매 사이클 NOGROUP 만 내면서 영영 저장되지 않는다.
            if (containsError(e, "BUSYGROUP")) {
                log.debug("[ChatStream] Group '{}' already exists for {}", props.getGroup(), streamKey);
                cache.add(streamKey);
                return;
            }
            // 아직 만들어지지 않은 스트림(예: 실패가 없어 비어 있는 retry 스트림)은 정상이다.
            // 스트림이 생기면 다음 사이클에 그룹도 만들어진다.
            if (!mkStream && containsError(e, "requires the key to exist")) {
                log.debug("[ChatStream] Stream {} does not exist yet, group creation deferred", streamKey);
                return;
            }
            log.warn("[ChatStream] Failed to create group '{}' for {}: {}", props.getGroup(), streamKey, e.getMessage());
        }
    }

    private boolean containsError(Throwable e, String token) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            String message = cause.getMessage();
            if (message != null && message.contains(token)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 고정 파티션(chat:messages:{0..N-1}) 전체를 XREADGROUP BLOCK 1회로 읽는다.
     * blockMs <= 0 이면 BLOCK 없이 즉시 반환한다(Redis BLOCK 0 은 무기한 대기).
     * 장기 전용 연결 하나를 재사용해 BLOCK 주기마다 TCP 연결을 새로 열고 닫지 않는다.
     */
    @SuppressWarnings("unchecked")
    public List<MapRecord<String, String, String>> readPartitionMessages() {
        List<String> keys = getPartitionStreamKeys();
        StreamOffset<byte[]>[] offsets = keys.stream()
                .map(key -> StreamOffset.create(serialize(key), ReadOffset.lastConsumed()))
                .toArray(StreamOffset[]::new);
        StreamReadOptions options = StreamReadOptions.empty().count(props.getBatchSize());
        if (props.getBlockMs() > 0) {
            options = options.block(Duration.ofMillis(props.getBlockMs()));
        }
        RedisConnection conn = getOrCreateBlockingConnection();
        try {
            List<ByteRecord> rawRecords = conn.streamCommands().xReadGroup(
                    Consumer.from(props.getGroup(), consumerName),
                    options,
                    offsets
            );
            if (rawRecords == null || rawRecords.isEmpty()) {
                return Collections.emptyList();
            }
            List<MapRecord<String, String, String>> records = new ArrayList<>(rawRecords.size());
            for (ByteRecord raw : rawRecords) {
                String streamKey = deserialize(raw.getStream());
                Map<String, String> body = new LinkedHashMap<>();
                for (Map.Entry<byte[], byte[]> entry : raw.getValue().entrySet()) {
                    String field = deserialize(entry.getKey());
                    String value = deserialize(entry.getValue());
                    if (field != null) {
                        body.put(field, value);
                    }
                }
                records.add(MapRecord.create(streamKey, body).withId(raw.getId()));
            }
            return records;
        } catch (Exception e) {
            if (containsError(e, "NOGROUP")) {
                initializedPartitionGroups.clear();
            } else {
                closeBlockingConnection();
            }
            throw e;
        }
    }

    /**
     * 고정 파티션 스트림의 idle pending 항목을 XAUTOCLAIM 으로 일괄 회수한다.
     */
    public List<MapRecord<String, String, String>> autoClaimIdleRecords(String streamKey) {
        List<MapRecord<String, String, String>> result = new ArrayList<>();
        String startId = ZERO_CURSOR;
        while (result.size() < AUTO_CLAIM_BATCH_SIZE) {
            int remaining = AUTO_CLAIM_BATCH_SIZE - result.size();
            AutoClaimBatch batch;
            try {
                batch = executeAutoClaim(streamKey, startId, remaining);
            } catch (Exception e) {
                if (containsError(e, "NOGROUP")) {
                    initializedPartitionGroups.remove(streamKey);
                    log.debug("[ChatStream] Group '{}' missing during XAUTOCLAIM for {}, recreating on next cycle",
                            props.getGroup(), streamKey);
                    break;
                }
                throw e;
            }
            if (batch == null) {
                break;
            }
            result.addAll(batch.records());
            String nextStartId = batch.nextStartId();
            if (nextStartId == null || ZERO_CURSOR.equals(nextStartId) || nextStartId.equals(startId)) {
                break;
            }
            startId = nextStartId;
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private AutoClaimBatch executeAutoClaim(String streamKey, String startId, int count) {
        ClaimedMessages<byte[], byte[]> claimed = redisTemplate.execute((RedisCallback<ClaimedMessages<byte[], byte[]>>) connection -> {
            Object nativeConnection = connection.getNativeConnection();
            if (!(nativeConnection instanceof RedisStreamAsyncCommands<?, ?> rawCommands)) {
                throw new IllegalStateException("Unsupported Redis connection for XAUTOCLAIM: "
                        + (nativeConnection == null ? "null" : nativeConnection.getClass().getName()));
            }
            RedisStreamAsyncCommands<byte[], byte[]> commands = (RedisStreamAsyncCommands<byte[], byte[]>) rawCommands;
            XAutoClaimArgs<byte[]> args = new XAutoClaimArgs<byte[]>()
                    .consumer(io.lettuce.core.Consumer.from(serialize(props.getGroup()), serialize(consumerName)))
                    .minIdleTime(props.getClaimIdleMs())
                    .startId(startId)
                    .count(count);
            try {
                return commands.xautoclaim(serialize(streamKey), args).get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted during XAUTOCLAIM", e);
            } catch (Exception e) {
                throw new IllegalStateException("XAUTOCLAIM failed for " + streamKey, e);
            }
        });
        if (claimed == null) {
            return null;
        }
        List<MapRecord<String, String, String>> records = new ArrayList<>();
        if (claimed.getMessages() != null) {
            for (StreamMessage<byte[], byte[]> message : claimed.getMessages()) {
                if (message == null || message.getId() == null || message.getBody() == null) {
                    continue;
                }
                Map<String, String> body = new LinkedHashMap<>();
                for (Map.Entry<byte[], byte[]> entry : message.getBody().entrySet()) {
                    String field = deserialize(entry.getKey());
                    String value = deserialize(entry.getValue());
                    if (field != null) {
                        body.put(field, value);
                    }
                }
                records.add(MapRecord.create(streamKey, body).withId(RecordId.of(message.getId())));
            }
        }
        return new AutoClaimBatch(claimed.getId(), records);
    }

    private byte[] serialize(String value) {
        RedisSerializer<String> serializer = redisTemplate.getStringSerializer();
        byte[] bytes = serializer.serialize(value);
        if (bytes == null) {
            throw new IllegalArgumentException("Failed to serialize value: " + value);
        }
        return bytes;
    }

    private String deserialize(Object value) {
        if (value == null) return null;
        if (value instanceof byte[] bytes) {
            return redisTemplate.getStringSerializer().deserialize(bytes);
        }
        return value.toString();
    }

    private record AutoClaimBatch(String nextStartId, List<MapRecord<String, String, String>> records) {}

    @SuppressWarnings("unchecked")
    public List<MapRecord<String, String, String>> readMessages(String streamKey) {
        return streamOps().read(
                Consumer.from(props.getGroup(), consumerName),
                StreamReadOptions.empty().count(props.getBatchSize()),
                StreamOffset.create(streamKey, ReadOffset.lastConsumed())
        );
    }

    public List<MapRecord<String, String, String>> claimIdleRecords(String streamKey) {
        PendingMessages pending = streamOps().pending(
                streamKey, props.getGroup(), Range.unbounded(), 100L
        );
        List<MapRecord<String, String, String>> result = new ArrayList<>();
        for (PendingMessage msg : pending) {
            if (msg.getElapsedTimeSinceLastDelivery().toMillis() < props.getClaimIdleMs()) {
                continue;
            }
            try {
                List<MapRecord<String, String, String>> claimed = claimSingle(streamKey, msg.getId());
                result.addAll(claimed);
            } catch (Exception e) {
                log.error("[ChatStream] Claim failed for {} in {}: {}", msg.getId(), streamKey, e.getMessage());
            }
        }
        return result;
    }

    /**
     * XACK 가 실제로 지운 pending 수(0 이면 이미 pending 이 아니었다). 실패는 기존처럼 삼키되 null 을 돌려
     * metric 이 성공으로 세지 않게 한다.
     */
    public Long ack(String streamKey, RecordId recordId) {
        try {
            return streamOps().acknowledge(streamKey, props.getGroup(), recordId);
        } catch (Exception e) {
            log.error("[ChatStream] ACK failed for {} in {}: {}", recordId, streamKey, e.getClass().getName());
            return null;
        }
    }

    public void sendToRetry(String originalKey, MapRecord<String, String, String> record,
                             int attempt, String errorMessage) {
        Map<String, String> fields = new LinkedHashMap<>(record.getValue());
        fields.put(ChatStreamField.ATTEMPT, String.valueOf(attempt));
        fields.putIfAbsent("originalStreamKey", originalKey);
        fields.putIfAbsent("originalStreamId", record.getId().getValue());
        fields.put("errorMessage", truncate(errorMessage, 500));
        streamOps().add(StreamRecords.newRecord().in(props.getRetryKey()).ofMap(fields));
    }

    public void sendToDlq(String originalKey, MapRecord<String, String, String> record,
                           String errorMessage) {
        Map<String, String> fields = new LinkedHashMap<>();
        // retry stream 에서 온 record 는 retry 키가 아니라 처음 stream 위치를 남겨야 원본 재주입이 가능하다.
        // 전환 중 originalStreamKey 가 옛 방별 키(chat:room:{roomId}:messages)를 가리키면,
        // 전환 완료 후 수동 재주입 시 새 파티션 키(chat:messages:{roomId mod N})로 바꿔 넣는다(#491).
        fields.put("originalStreamKey", record.getValue().getOrDefault("originalStreamKey", originalKey));
        fields.put("originalStreamId", record.getValue().getOrDefault("originalStreamId", record.getId().getValue()));
        fields.put("payload", gson.toJson(record.getValue()));
        fields.put("errorMessage", truncate(errorMessage, 500));
        fields.put("failedAt", String.valueOf(System.currentTimeMillis()));
        // 생성 시점 trace context 를 그대로 옮긴다(실패한 소비 시도의 context 가 아니다).
        copyIfPresent(record.getValue(), fields, ChatStreamField.TRACEPARENT);
        copyIfPresent(record.getValue(), fields, ChatStreamField.TRACESTATE);
        streamOps().add(StreamRecords.newRecord().in(props.getDlqKey()).ofMap(fields));
    }

    @SuppressWarnings("unchecked")
    private List<MapRecord<String, String, String>> claimSingle(String streamKey, RecordId recordId) {
        return (List<MapRecord<String, String, String>>) (List<?>) streamOps().claim(
                streamKey, props.getGroup(), consumerName,
                Duration.ofMillis(props.getClaimIdleMs()),
                recordId
        );
    }

    private void copyIfPresent(Map<String, String> from, Map<String, String> to, String key) {
        String value = from.get(key);
        if (value != null) to.put(key, value);
    }

    private StreamOperations<String, String, String> streamOps() {
        return redisTemplate.opsForStream();
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }
}
