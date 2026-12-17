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
    // 채팅 서버와 동일한 고정 파티션 수(chat:messages:{0..15}). 재해싱 없이 환경변수로 바뀌면 메시지가 누락되므로 상수로 고정한다.
    public static final int PARTITION_COUNT = 16;

    private String group;
    private int batchSize;
    private long blockMs;
    private long claimIdleMs;
    private int retryMax;
    private String retryKey;
    private String dlqKey;
    // backlog snapshot 한 번에 보는 방 stream 최대 수. 넘으면 부분 집계로 표시한다.
    private int snapshotMaxKeys = 1000;

    public int getPartitionCount() {
        return PARTITION_COUNT;
    }

    public String partitionKey(int partition) {
        return PARTITION_KEY_PREFIX + partition;
    }

    public String partitionKeyForRoom(long roomId) {
        return partitionKey(Math.floorMod(roomId, PARTITION_COUNT));
    }

    public List<String> partitionKeys() {
        return IntStream.range(0, PARTITION_COUNT)
                .mapToObj(this::partitionKey)
                .toList();
    }

    public boolean isPartitionKey(String streamKey) {
        return streamKey != null && streamKey.startsWith(PARTITION_KEY_PREFIX);
    }
}
