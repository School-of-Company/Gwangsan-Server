package team.startup.gwangsan.adapter.stream.chat;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Component
@RequiredArgsConstructor
public class ChatStreamConsumerWorker implements SmartLifecycle {

    private static final String PARTITION_CONSUMER_THREAD_NAME = "chat-stream-partition-consumer";

    private final ChatStreamRedisAdapter redisAdapter;
    private final ChatStreamMessageProcessor processor;
    private final ChatStreamProperties props;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Thread consumerThread;

    /**
     * 고정 파티션(chat:messages:{0..N-1}) XREADGROUP BLOCK 소비는 전용 스레드에서 돌린다.
     * Spring 기본 단일 스케줄러 스레드를 BLOCK 읽기가 붙잡아 재처리(reclaim)·옛 경로·backlog 샘플러가 멈추지 않게 한다.
     */
    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        Thread thread = new Thread(this::partitionConsumeLoop, PARTITION_CONSUMER_THREAD_NAME);
        thread.setDaemon(true);
        consumerThread = thread;
        thread.start();
    }

    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        Thread thread = consumerThread;
        if (thread != null) {
            long waitMs = Math.max(1000L, props.getBlockMs() + 500L);
            try {
                thread.join(waitMs);
                if (thread.isAlive()) {
                    thread.interrupt();
                    thread.join(1000L);
                }
            } catch (InterruptedException e) {
                thread.interrupt();
                Thread.currentThread().interrupt();
            }
            consumerThread = null;
        }
        redisAdapter.closeBlockingConnection();
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE;
    }

    private void partitionConsumeLoop() {
        while (running.get()) {
            try {
                consumePartitionMessages();
            } catch (Exception e) {
                if (!running.get() || isInterrupted(e)) {
                    break;
                }
                log.error("[ChatStream] Error consuming partition streams: {}", e.getMessage());
                sleepQuietly(Math.max(100L, props.getBlockMs()));
            }
        }
    }

    public void consumePartitionMessages() {
        redisAdapter.ensurePartitionGroupsExist();
        List<MapRecord<String, String, String>> records = redisAdapter.readPartitionMessages();
        if (records == null || records.isEmpty()) {
            return;
        }
        for (MapRecord<String, String, String> record : records) {
            String streamKey = record.getStream();
            try {
                int attempt = parseAttempt(record.getValue());
                processor.process(streamKey, record, attempt);
            } catch (Exception e) {
                log.error("[ChatStream] Error processing partition stream {}: {}", streamKey, e.getMessage());
            }
        }
    }

    /**
     * 전환 1단계(#491): 옛 방별 스트림(chat:room:*:messages, SCAN 경로)과 retry 스트림을 계속 소비한다.
     * 제거 조건: 채팅 서버 XADD 가 chat:messages:{roomId mod N} 으로 전환 완료되고,
     * 모든 옛 방별 스트림의 consumer group lag 와 PENDING 이 0 으로 확인되면 옛 방별 키 SCAN/읽기 경로를 제거하고
     * retry 스트림만 남긴다.
     */
    @Scheduled(fixedDelayString = "${chat.stream.blockMs:2000}")
    public void consumeMessages() {
        redisAdapter.refreshStreamKeys();

        Set<String> allKeys = new HashSet<>(redisAdapter.getKnownStreamKeys());
        allKeys.add(props.getRetryKey());

        for (String streamKey : allKeys) {
            try {
                redisAdapter.ensureGroupExists(streamKey);
                List<MapRecord<String, String, String>> records = redisAdapter.readMessages(streamKey);
                if (records == null) continue;
                boolean retryStream = streamKey.equals(props.getRetryKey());
                for (MapRecord<String, String, String> record : records) {
                    if (retryStream && !isRetryDue(record)) continue; // ACK 없이 pending 에 남겨 reclaim 이 처리한다
                    int attempt = parseAttempt(record.getValue());
                    processor.process(streamKey, record, attempt);
                }
            } catch (Exception e) {
                log.error("[ChatStream] Error processing stream {}: {}", streamKey, e.getMessage());
            }
        }
    }

    @Scheduled(fixedDelay = 60000)
    public void reclaimPendingMessages() {
        // 고정 파티션 스트림은 파티션별 XAUTOCLAIM 으로 재처리한다.
        redisAdapter.ensurePartitionGroupsExist();
        for (String partitionKey : redisAdapter.getPartitionStreamKeys()) {
            try {
                List<MapRecord<String, String, String>> claimed = redisAdapter.autoClaimIdleRecords(partitionKey);
                if (claimed == null) continue;
                for (MapRecord<String, String, String> record : claimed) {
                    int attempt = parseAttempt(record.getValue());
                    processor.process(partitionKey, record, attempt);
                }
            } catch (Exception e) {
                log.error("[ChatStream] Error auto-claiming pending for {}: {}", partitionKey, e.getMessage());
            }
        }

        // 전환 1단계(#491): 옛 방별 스트림(lag·PENDING 0 확인 후 제거)과 retry 스트림 재처리 유지.
        Set<String> legacyAndRetryKeys = new HashSet<>(redisAdapter.getKnownStreamKeys());
        legacyAndRetryKeys.add(props.getRetryKey());

        for (String streamKey : legacyAndRetryKeys) {
            try {
                List<MapRecord<String, String, String>> claimed = redisAdapter.claimIdleRecords(streamKey);
                if (claimed == null) continue;
                for (MapRecord<String, String, String> record : claimed) {
                    int attempt = parseAttempt(record.getValue());
                    processor.process(streamKey, record, attempt);
                }
            } catch (Exception e) {
                log.error("[ChatStream] Error reclaiming pending for {}: {}", streamKey, e.getMessage());
            }
        }
    }

    private boolean isInterrupted(Throwable e) {
        if (Thread.currentThread().isInterrupted()) {
            return true;
        }
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof InterruptedException) {
                return true;
            }
        }
        return false;
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * retry record 는 retry stream 에 들어간 지 claimIdleMs 가 지나야 다시 시도한다. 바로 다시 읽으면
     * retryMax 회가 몇 초 안에 소진돼 짧은 DB 장애에도 DLQ 로 간다(#464). 아직 이른 record 는 pending 에
     * 남고 reclaimPendingMessages 가 idle 시간이 지난 뒤 가져간다.
     * ponytail: 시도 간격은 claimIdleMs~claimIdleMs+60s 고정. attempt 별 지수 백오프가 필요하면 여기서 계산.
     */
    private boolean isRetryDue(MapRecord<String, String, String> record) {
        return System.currentTimeMillis() - record.getId().getTimestamp() >= props.getClaimIdleMs();
    }

    private int parseAttempt(Map<String, String> body) {
        String val = body.get(ChatStreamField.ATTEMPT);
        if (val == null) return 0;
        try {
            return Integer.parseInt(val);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
