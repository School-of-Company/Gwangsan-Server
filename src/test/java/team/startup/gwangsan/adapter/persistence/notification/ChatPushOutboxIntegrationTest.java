package team.startup.gwangsan.adapter.persistence.notification;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MariaDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import team.startup.gwangsan.adapter.integration.chat.ChatBlockBridge;
import team.startup.gwangsan.adapter.integration.chat.ChatMemberBridge;
import team.startup.gwangsan.adapter.integration.chat.ChatPushBridge;
import team.startup.gwangsan.adapter.persistence.block.MemberBlockPersistenceAdapter;
import team.startup.gwangsan.adapter.persistence.chat.ChatMessagePersistenceAdapter;
import team.startup.gwangsan.adapter.persistence.chat.ChatRoomJpaEntity;
import team.startup.gwangsan.adapter.persistence.chat.ChatRoomPersistenceAdapter;
import team.startup.gwangsan.adapter.persistence.member.MemberJpaEntity;
import team.startup.gwangsan.adapter.persistence.member.MemberPersistenceAdapter;
import team.startup.gwangsan.application.block.service.BlockQueryService;
import team.startup.gwangsan.application.chat.data.SaveChatMessageCommand;
import team.startup.gwangsan.application.chat.service.SaveChatMessageService;
import team.startup.gwangsan.application.member.service.MemberAccountService;
import team.startup.gwangsan.application.notification.data.ChatPushOutboxCleanupResult;
import team.startup.gwangsan.application.notification.port.out.LoadPushTokensPort;
import team.startup.gwangsan.application.notification.port.out.PushSenderPort;
import team.startup.gwangsan.application.notification.service.CleanupChatPushOutboxService;
import team.startup.gwangsan.application.notification.service.EnqueueChatPushService;
import team.startup.gwangsan.application.notification.service.RelayChatPushOutboxService;
import team.startup.gwangsan.application.notification.service.SendPushService;
import team.startup.gwangsan.domain.chat.model.MessageType;
import team.startup.gwangsan.domain.member.model.MemberRole;
import team.startup.gwangsan.domain.member.model.MemberStatus;
import team.startup.gwangsan.domain.notification.model.ChatPushOutboxStatus;
import team.startup.gwangsan.domain.notification.model.NotificationType;
import team.startup.gwangsan.domain.notification.model.PushMessage;
import team.startup.gwangsan.domain.notification.model.PushOutcome;
import team.startup.gwangsan.infrastructure.config.QueryDslConfig;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;

@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.jpa.show-sql=false"})
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        QueryDslConfig.class,
        SaveChatMessageService.class,
        ChatRoomPersistenceAdapter.class,
        ChatMessagePersistenceAdapter.class,
        ChatMemberBridge.class,
        MemberAccountService.class,
        MemberPersistenceAdapter.class,
        ChatBlockBridge.class,
        BlockQueryService.class,
        MemberBlockPersistenceAdapter.class,
        ChatPushBridge.class,
        EnqueueChatPushService.class,
        RelayChatPushOutboxService.class,
        CleanupChatPushOutboxService.class,
        ChatPushOutboxPersistenceAdapter.class,
        SendPushService.class
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("채팅 푸시 아웃박스 MariaDB 통합 테스트")
class ChatPushOutboxIntegrationTest {

    @Container
    static final MariaDBContainer<?> mariadb = new MariaDBContainer<>("mariadb:11.4");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mariadb::getJdbcUrl);
        registry.add("spring.datasource.username", mariadb::getUsername);
        registry.add("spring.datasource.password", mariadb::getPassword);
        registry.add("spring.datasource.driver-class-name", mariadb::getDriverClassName);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
    }

    @MockitoBean private LoadPushTokensPort loadPushTokensPort;
    @MockitoBean private PushSenderPort pushSenderPort;

    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private SaveChatMessageService saveChatMessageService;
    @Autowired private ChatPushOutboxPersistenceAdapter outboxAdapter;
    @Autowired private SendPushService sendPushService;
    @Autowired private RelayChatPushOutboxService relayService;
    @Autowired private CleanupChatPushOutboxService cleanupService;

    private Fixture fixture;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM tbl_chat_push_outbox");
        fixture = new TransactionTemplate(transactionManager).execute(status -> {
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            MemberJpaEntity buyer = MemberJpaEntity.builder()
                    .name("buyer-" + suffix).nickname("buyer-" + suffix).phoneNumber("010" + suffix)
                    .password("pw").role(MemberRole.ROLE_USER).status(MemberStatus.ACTIVE).build();
            MemberJpaEntity seller = MemberJpaEntity.builder()
                    .name("seller-" + suffix).nickname("seller-" + suffix).phoneNumber("011" + suffix)
                    .password("pw").role(MemberRole.ROLE_USER).status(MemberStatus.ACTIVE).build();
            entityManager.persist(buyer);
            entityManager.persist(seller);
            ChatRoomJpaEntity room = ChatRoomJpaEntity.builder()
                    .buyer(buyer).seller(seller).createdAt(LocalDateTime.now()).isActive(true).build();
            entityManager.persist(room);
            return new Fixture(buyer.getId(), seller.getId(), room.getId());
        });
        given(loadPushTokensPort.loadTokens(anyList())).willReturn(List.of("ExponentPushToken[seller]"));
    }

    @Test
    @DisplayName("메시지 커밋 후 릴레이 전 프로세스 중단을 흉내내도 재시작 후 새 릴레이가 전송하고 SENT 로 표시한다")
    void it_delivers_after_simulated_crash_between_commit_and_relay() {
        List<PushMessage> sentMessages = new CopyOnWriteArrayList<>();
        given(pushSenderPort.send(any(), anyList())).willAnswer(invocation -> {
            sentMessages.add(invocation.getArgument(0));
            return PushOutcome.SENT;
        });

        LocalDateTime createdAt = LocalDateTime.of(2026, 12, 17, 10, 0, 0);
        SaveChatMessageCommand command = new SaveChatMessageCommand(
                50001L, fixture.roomId(), fixture.buyerId(), "안녕", null, MessageType.TEXT, createdAt);
        saveChatMessageService.execute(command);

        // 커밋 직후(릴레이 실행 전): 아웃박스 행이 PENDING 으로 DB 에 영속되어 있고 아직 전송되지 않았다.
        assertThat(statusOf(50001L)).isEqualTo(ChatPushOutboxStatus.PENDING.name());
        assertThat(sentMessages).isEmpty();

        // 프로세스 재시작을 흉내내어 새로운 릴레이 인스턴스를 만들어 실행한다.
        RelayChatPushOutboxService restartedRelay = new RelayChatPushOutboxService(outboxAdapter, sendPushService);
        int processed = restartedRelay.relayBatch(10);

        assertThat(processed).isEqualTo(1);
        assertThat(statusOf(50001L)).isEqualTo(ChatPushOutboxStatus.SENT.name());
        assertThat(sentMessages).hasSize(1);
        assertThat(sentMessages.getFirst().type()).isEqualTo(NotificationType.CHATTING);
        assertThat(sentMessages.getFirst().sourceId()).isEqualTo(fixture.roomId());
        assertThat(sentMessages.getFirst().collapseKey()).isEqualTo("50001");

        // replay 경로에서는 아웃박스 행을 다시 기록하거나 상태를 되돌리지 않는다.
        saveChatMessageService.execute(command);
        assertThat(outboxCount(50001L)).isEqualTo(1);
        assertThat(statusOf(50001L)).isEqualTo(ChatPushOutboxStatus.SENT.name());
    }

    @Test
    @DisplayName("전송 실패 시 지수 백오프로 최대 5회 재시도하고 넘으면 FAILED 로 전환한다")
    void it_retries_with_backoff_up_to_5_attempts_then_marks_failed() {
        AtomicInteger attempts = new AtomicInteger();
        given(pushSenderPort.send(any(), anyList())).willAnswer(invocation -> {
            attempts.incrementAndGet();
            return PushOutcome.FAILED;
        });

        LocalDateTime t0 = LocalDateTime.of(2026, 12, 17, 11, 0, 0);
        outboxAdapter.enqueue(50002L, fixture.sellerId(), fixture.roomId(), t0);

        // 1차 시도 실패 → +10초 백오프
        assertThat(relayService.relayBatch(10, t0)).isEqualTo(1);
        assertThat(statusOf(50002L)).isEqualTo("PENDING");
        assertThat(attemptCountOf(50002L)).isEqualTo(1);

        // 백오프 전에는 잡히지 않는다.
        assertThat(relayService.relayBatch(10, t0.plusSeconds(5))).isZero();

        // 2차(+10s) → +30s, 3차(+40s) → +90s, 4차(+130s) → +270s
        assertThat(relayService.relayBatch(10, t0.plusSeconds(10))).isEqualTo(1);
        assertThat(attemptCountOf(50002L)).isEqualTo(2);
        assertThat(relayService.relayBatch(10, t0.plusSeconds(39))).isZero();

        assertThat(relayService.relayBatch(10, t0.plusSeconds(40))).isEqualTo(1);
        assertThat(attemptCountOf(50002L)).isEqualTo(3);
        assertThat(relayService.relayBatch(10, t0.plusSeconds(129))).isZero();

        assertThat(relayService.relayBatch(10, t0.plusSeconds(130))).isEqualTo(1);
        assertThat(attemptCountOf(50002L)).isEqualTo(4);
        assertThat(relayService.relayBatch(10, t0.plusSeconds(399))).isZero();

        // 5차(+400s) 실패 → FAILED 전환
        assertThat(relayService.relayBatch(10, t0.plusSeconds(400))).isEqualTo(1);
        assertThat(statusOf(50002L)).isEqualTo("FAILED");
        assertThat(attemptCountOf(50002L)).isEqualTo(5);
        assertThat(attempts.get()).isEqualTo(5);

        // FAILED 행은 이후 릴레이가 다시 잡지 않는다.
        assertThat(relayService.relayBatch(10, t0.plusHours(2))).isZero();
        assertThat(attempts.get()).isEqualTo(5);
    }

    @Test
    @DisplayName("동시 릴레이 2개가 같은 행을 경쟁해도 SKIP LOCKED 와 리스로 정확히 1번만 전송한다")
    void it_sends_once_when_two_relays_run_concurrently() throws Exception {
        AtomicInteger sendCount = new AtomicInteger();
        given(pushSenderPort.send(any(), anyList())).willAnswer(invocation -> {
            Thread.sleep(150);
            sendCount.incrementAndGet();
            return PushOutcome.SENT;
        });

        LocalDateTime now = LocalDateTime.of(2026, 12, 17, 12, 0, 0);
        outboxAdapter.enqueue(50003L, fixture.sellerId(), fixture.roomId(), now);

        RelayChatPushOutboxService relayA = new RelayChatPushOutboxService(outboxAdapter, sendPushService);
        RelayChatPushOutboxService relayB = new RelayChatPushOutboxService(outboxAdapter, sendPushService);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<Integer> f1 = executor.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return relayA.relayBatch(10, now);
            });
            Future<Integer> f2 = executor.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return relayB.relayBatch(10, now);
            });
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            int totalClaimed = f1.get(20, TimeUnit.SECONDS) + f2.get(20, TimeUnit.SECONDS);
            assertThat(totalClaimed).isEqualTo(1);
        }

        assertThat(sendCount.get()).isEqualTo(1);
        assertThat(statusOf(50003L)).isEqualTo("SENT");
    }

    @Test
    @DisplayName("리스 보유 중 크래시가 나도 lease_until 만료 후 다른 릴레이가 재선점해 전송한다")
    void it_recovers_expired_processing_lease() {
        given(pushSenderPort.send(any(), anyList())).willReturn(PushOutcome.SENT);

        LocalDateTime t0 = LocalDateTime.of(2026, 12, 17, 13, 0, 0);
        outboxAdapter.enqueue(50004L, fixture.sellerId(), fixture.roomId(), t0);

        // 리스 선점 후 markSent 없이 중단(크래시) 시뮬레이션
        var claimed = outboxAdapter.claimBatch(10, t0, t0.plusSeconds(60));
        assertThat(claimed).hasSize(1);
        assertThat(statusOf(50004L)).isEqualTo("PROCESSING");

        // 만료 전에는 다른 릴레이가 잡지 않는다.
        assertThat(relayService.relayBatch(10, t0.plusSeconds(30))).isZero();

        // 만료 후 다른 릴레이가 재선점해 전송하고 SENT 로 표시한다.
        assertThat(relayService.relayBatch(10, t0.plusSeconds(61))).isEqualTo(1);
        assertThat(statusOf(50004L)).isEqualTo("SENT");
    }

    @Test
    @DisplayName("느린 전송으로 리스가 만료에 도달하면 남은 항목은 보내지 않고 다음 주기의 다른 릴레이가 1번만 전송한다")
    void it_stops_batch_on_slow_send_lease_expiry_and_avoids_duplicate_send() {
        List<String> sentCollapseKeys = new CopyOnWriteArrayList<>();
        LocalDateTime t0 = LocalDateTime.of(2026, 12, 17, 14, 0, 0);
        AtomicReference<LocalDateTime> clockA = new AtomicReference<>(t0);

        given(pushSenderPort.send(any(), anyList())).willAnswer(invocation -> {
            PushMessage msg = invocation.getArgument(0);
            sentCollapseKeys.add(msg.collapseKey());
            if ("50011".equals(msg.collapseKey())) {
                // 첫 항목 전송이 56초 걸려 리스 안전 여유(55초)를 넘긴 상황을 흉내낸다.
                clockA.set(t0.plusSeconds(56));
            }
            return PushOutcome.SENT;
        });

        outboxAdapter.enqueue(50011L, fixture.sellerId(), fixture.roomId(), t0);
        outboxAdapter.enqueue(50012L, fixture.sellerId(), fixture.roomId(), t0);

        RelayChatPushOutboxService relayA = new RelayChatPushOutboxService(outboxAdapter, sendPushService);
        RelayChatPushOutboxService relayB = new RelayChatPushOutboxService(outboxAdapter, sendPushService);

        // 릴레이 A 는 2건을 선점하지만 첫 항목 후 리스 만료 임박을 감지하고 두 번째 항목은 보내지 않는다.
        assertThat(relayA.relayBatch(10, clockA::get)).isEqualTo(1);
        assertThat(statusOf(50011L)).isEqualTo("SENT");
        assertThat(statusOf(50012L)).isEqualTo("PROCESSING");
        assertThat(sentCollapseKeys).containsExactly("50011");

        // 리스 만료 후 릴레이 B 가 남은 두 번째 항목만 재선점해 전송한다(각 항목 정확히 1회).
        assertThat(relayB.relayBatch(10, t0.plusSeconds(61))).isEqualTo(1);
        assertThat(statusOf(50012L)).isEqualTo("SENT");
        assertThat(sentCollapseKeys).containsExactly("50011", "50012");
    }

    @Test
    @DisplayName("리스를 잃은 릴레이의 markSent/markRetry/markFailed 는 조건부 UPDATE 로 거절되어 다른 릴레이 상태를 덮어쓰지 않는다")
    void it_rejects_stale_lease_updates_on_mark_sent_retry_and_failed() {
        LocalDateTime t0 = LocalDateTime.of(2026, 12, 17, 15, 0, 0);
        outboxAdapter.enqueue(50013L, fixture.sellerId(), fixture.roomId(), t0);

        // 릴레이 A 가 leaseA 로 선점
        LocalDateTime leaseA = t0.plusSeconds(60);
        var claimedByA = outboxAdapter.claimBatch(10, t0, leaseA);
        assertThat(claimedByA).hasSize(1);
        Long outboxId = claimedByA.getFirst().id();

        // 리스 만료 후 릴레이 B 가 leaseB 로 재선점
        LocalDateTime t1 = t0.plusSeconds(61);
        LocalDateTime leaseB = t1.plusSeconds(60);
        var claimedByB = outboxAdapter.claimBatch(10, t1, leaseB);
        assertThat(claimedByB).hasSize(1);

        // 릴레이 A 가 뒤늦게 결과 기록을 시도해도 lease_until 불일치로 모두 거절된다.
        assertThat(outboxAdapter.markRetry(outboxId, leaseA, 1, t1.plusSeconds(10), "stale-retry", t1)).isFalse();
        assertThat(outboxAdapter.markFailed(outboxId, leaseA, 5, "stale-failed", t1)).isFalse();
        assertThat(outboxAdapter.markSent(outboxId, leaseA, t1)).isFalse();
        assertThat(statusOf(50013L)).isEqualTo("PROCESSING");
        assertThat(attemptCountOf(50013L)).isZero();

        // 리스를 쥔 릴레이 B 의 markSent 만 성공한다.
        assertThat(outboxAdapter.markSent(outboxId, leaseB, t1.plusSeconds(1))).isTrue();
        assertThat(statusOf(50013L)).isEqualTo("SENT");

        // SENT 이후에도 이전 리스로 덮어쓰지 못한다.
        assertThat(outboxAdapter.markRetry(outboxId, leaseB, 1, t1.plusSeconds(20), "late-retry", t1.plusSeconds(2))).isFalse();
        assertThat(statusOf(50013L)).isEqualTo("SENT");
    }

    @Test
    @DisplayName("정리 배치는 SENT 7일, FAILED 30일 경과 행만 삭제한다")
    void it_cleans_up_expired_sent_and_failed_rows_only() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 17, 4, 15, 0);
        insertRow(60001L, "SENT", now.minusDays(8), now.minusDays(8));
        insertRow(60002L, "SENT", now.minusDays(6), now.minusDays(6));
        insertRow(60003L, "FAILED", null, now.minusDays(31));
        insertRow(60004L, "FAILED", null, now.minusDays(29));
        insertRow(60005L, "PENDING", null, now.minusDays(40));

        ChatPushOutboxCleanupResult result = cleanupService.cleanup(now);

        assertThat(result).isEqualTo(new ChatPushOutboxCleanupResult(1, 1));
        assertThat(outboxCount(60001L)).isZero();
        assertThat(outboxCount(60002L)).isEqualTo(1);
        assertThat(outboxCount(60003L)).isZero();
        assertThat(outboxCount(60004L)).isEqualTo(1);
        assertThat(outboxCount(60005L)).isEqualTo(1);
    }

    private void insertRow(long messageId, String status, LocalDateTime sentAt, LocalDateTime updatedAt) {
        jdbc.update("""
                        INSERT INTO tbl_chat_push_outbox
                            (message_id, recipient_id, room_id, status, attempt_count, next_retry_at, lease_until, sent_at, created_at, updated_at)
                        VALUES (?, ?, ?, ?, 0, ?, NULL, ?, ?, ?)
                        """,
                messageId, fixture.sellerId(), fixture.roomId(), status,
                "PENDING".equals(status) ? Timestamp.valueOf(updatedAt) : null,
                sentAt == null ? null : Timestamp.valueOf(sentAt),
                Timestamp.valueOf(updatedAt),
                Timestamp.valueOf(updatedAt));
    }

    private String statusOf(long messageId) {
        return jdbc.queryForObject(
                "SELECT status FROM tbl_chat_push_outbox WHERE message_id = ?", String.class, messageId);
    }

    private int attemptCountOf(long messageId) {
        return jdbc.queryForObject(
                "SELECT attempt_count FROM tbl_chat_push_outbox WHERE message_id = ?", Integer.class, messageId);
    }

    private int outboxCount(long messageId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM tbl_chat_push_outbox WHERE message_id = ?", Integer.class, messageId);
    }

    private record Fixture(Long buyerId, Long sellerId, Long roomId) {
    }
}
