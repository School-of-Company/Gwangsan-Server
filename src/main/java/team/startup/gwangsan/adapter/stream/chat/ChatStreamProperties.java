package team.startup.gwangsan.adapter.stream.chat;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.stream.IntStream;

@Getter
@Setter
@ConfigurationProperties(prefix = "chat.stream")
public class ChatStreamProperties {
    public static final String PARTITION_KEY_PREFIX = "chat:messages:";

    private String group;
    // 고정 파티션 수(chat:messages:{0..partitionCount-1}). 변경하려면 재해싱 절차가 필요하다.
    private int partitionCount = 16;
    private int batchSize;
    private long blockMs;
    private long claimIdleMs;
    private int retryMax;
    private String retryKey;
    private String dlqKey;
    // backlog snapshot 한 번에 보는 방 stream 최대 수. 넘으면 부분 집계로 표시한다.
    private int snapshotMaxKeys = 1000;

    public String partitionKey(int partition) {
        return PARTITION_KEY_PREFIX + partition;
    }

    public String partitionKeyForRoom(long roomId) {
        return partitionKey(Math.floorMod(roomId, requireValidPartitionCount()));
    }

    public List<String> partitionKeys() {
        return IntStream.range(0, requireValidPartitionCount())
                .mapToObj(this::partitionKey)
                .toList();
    }

    public boolean isPartitionKey(String streamKey) {
        return streamKey != null && streamKey.startsWith(PARTITION_KEY_PREFIX);
    }

    private int requireValidPartitionCount() {
        if (partitionCount < 1) {
            throw new IllegalStateException("chat.stream.partitionCount must be >= 1, got " + partitionCount);
        }
        return partitionCount;
    }
}
