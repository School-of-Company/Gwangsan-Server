package team.startup.gwangsan.adapter.stream.chat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.api.OpenTelemetry;
import com.google.gson.Gson;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.repository.configuration.EnableRedisRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MariaDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import team.startup.gwangsan.adapter.persistence.block.MemberBlockJpaEntity;
import team.startup.gwangsan.adapter.event.chat.ChatMessageMutationEventPublisher;
import team.startup.gwangsan.adapter.integration.chat.ChatBlockBridge;
import team.startup.gwangsan.adapter.integration.chat.ChatMemberBridge;
import team.startup.gwangsan.adapter.integration.chat.ChatPushBridge;
import team.startup.gwangsan.adapter.persistence.chat.ChatMessageJpaEntity;
import team.startup.gwangsan.adapter.persistence.chat.ChatMessageJpaRepository;
import team.startup.gwangsan.adapter.persistence.chat.ChatMessagePersistenceAdapter;
import team.startup.gwangsan.adapter.persistence.member.MemberPersistenceAdapter;
import team.startup.gwangsan.application.member.service.MemberAccountService;
import team.startup.gwangsan.adapter.persistence.chat.ChatRoomJpaEntity;
import team.startup.gwangsan.adapter.persistence.chat.ChatRoomJpaRepository;
import team.startup.gwangsan.adapter.persistence.chat.ChatRoomPersistenceAdapter;
import team.startup.gwangsan.application.chat.data.ChatMessageMutationEvent;
import team.startup.gwangsan.application.chat.data.SaveChatMessageCommand;
import team.startup.gwangsan.application.chat.port.in.SaveChatMessageUseCase;
import team.startup.gwangsan.application.chat.service.ChatMessageMutationService;
import team.startup.gwangsan.application.chat.service.SaveChatMessageService;
import team.startup.gwangsan.domain.chat.model.MessageType;
import team.startup.gwangsan.domain.common.ActorContext;
import team.startup.gwangsan.adapter.persistence.image.ImageJpaEntity;
import team.startup.gwangsan.adapter.persistence.member.MemberJpaEntity;
import team.startup.gwangsan.domain.member.model.MemberRole;
import team.startup.gwangsan.domain.member.model.MemberStatus;
import team.startup.gwangsan.adapter.persistence.notification.ChatPushOutboxPersistenceAdapter;
import team.startup.gwangsan.adapter.persistence.notification.DeviceToken;
import team.startup.gwangsan.application.notification.service.EnqueueChatPushService;
import team.startup.gwangsan.domain.notification.model.OsType;
import team.startup.gwangsan.adapter.persistence.notification.DeviceTokenRepository;
import team.startup.gwangsan.infrastructure.config.QueryDslConfig;
import team.startup.gwangsan.adapter.persistence.block.MemberBlockPersistenceAdapter;
import team.startup.gwangsan.application.block.service.BlockQueryService;
import team.startup.gwangsan.domain.common.exception.GlobalException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.jpa.show-sql=false"})
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ImportAutoConfiguration(RedisAutoConfiguration.class)
@Import({QueryDslConfig.class, SaveChatMessageService.class, ChatMessageMutationService.class,
        ChatRoomPersistenceAdapter.class, ChatMessagePersistenceAdapter.class, ChatMemberBridge.class, MemberAccountService.class, MemberPersistenceAdapter.class, ChatBlockBridge.class,
        ChatPushBridge.class, EnqueueChatPushService.class, ChatPushOutboxPersistenceAdapter.class,
        ChatMessageMutationEventPublisher.class, BlockQueryService.class, MemberBlockPersistenceAdapter.class,
        ChatMessageIdempotencyIntegrationTest.EventConfiguration.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ChatMessageIdempotencyIntegrationTest {
    @Container
    static final MariaDBContainer<?> mariadb = new MariaDBContainer<>("mariadb:11.4");
    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mariadb::getJdbcUrl);
        registry.add("spring.datasource.username", mariadb::getUsername);
        registry.add("spring.datasource.password", mariadb::getPassword);
        registry.add("spring.datasource.driver-class-name", mariadb::getDriverClassName);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @TestConfiguration
    @EnableRedisRepositories(basePackageClasses = DeviceTokenRepository.class)
    static class EventConfiguration {
        @Bean
        CommittedEvents committedEvents() { return new CommittedEvents(); }
    }

    static class CommittedEvents {
        final AtomicInteger mutations = new AtomicInteger();

        @TransactionalEventListener
        public void receive(ChatMessageMutationEvent event) { mutations.incrementAndGet(); }
    }

    @Autowired EntityManager entityManager;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired SaveChatMessageService service;
    @Autowired ChatMessageMutationService mutations;
    @Autowired ChatMessageJpaRepository messages;
    @Autowired ChatRoomJpaRepository rooms;
    @Autowired DeviceTokenRepository deviceTokens;
    @Autowired StringRedisTemplate redisTemplate;
    @Autowired JdbcTemplate jdbc;
    @Autowired CommittedEvents events;
    @Autowired ChatMessagePersistenceAdapter messagePort;
    private Fixture fixture;
    private ChatStreamProperties props;
    private ChatStreamConsumerWorker worker;
    private ChatStreamRedisAdapter adapter;
    private ChatStreamMessageProcessor processor;
    private String stream;

    @BeforeEach
    void setUp() {
        try (var connection = redisTemplate.getConnectionFactory().getConnection()) {
            connection.serverCommands().flushDb();
        }
        fixture = new TransactionTemplate(transactionManager).execute(status -> {
            String suffix = UUID.randomUUID().toString();
            MemberJpaEntity buyer = member("buyer-" + suffix);
            MemberJpaEntity seller = member("seller-" + suffix);
            entityManager.persist(buyer);
            entityManager.persist(seller);
            ChatRoomJpaEntity room = ChatRoomJpaEntity.builder().buyer(buyer).seller(seller)
                    .createdAt(LocalDateTime.now()).isActive(true).build();
            entityManager.persist(room);
            MemberJpaEntity outsider = member("outsider-" + suffix);
            entityManager.persist(outsider);
            ImageJpaEntity image = ImageJpaEntity.builder().imageUrl("https://example.test/image")
                    .uploaderId(buyer.getId()).build();
            entityManager.persist(image);
            ImageJpaEntity sellerImage = ImageJpaEntity.builder().imageUrl("https://example.test/seller-image")
                    .uploaderId(seller.getId()).build();
            entityManager.persist(sellerImage);
            return new Fixture(buyer.getId(), seller.getId(), room.getId(), image.getId(),
                    outsider.getId(), sellerImage.getId());
        });
        deviceTokens.save(DeviceToken.builder().deviceId("test-device").userId(fixture.sellerId())
                .deviceToken("test-token").osType(OsType.ANDROID).build());
        jdbc.update("DELETE FROM tbl_chat_push_outbox");
        events.mutations.set(0);
        stream = "chat:room:" + fixture.roomId() + ":messages";
        props = new ChatStreamProperties();
        props.setGroup("idempotency-test");
        props.setBatchSize(20);
        props.setClaimIdleMs(0);
        props.setRetryMax(5);
        props.setRetryKey("chat:retry:messages");
        props.setDlqKey("chat:dlq:messages");
        adapter = new ChatStreamRedisAdapter(redisTemplate, props, new Gson());
        adapter.init();
        processor = new ChatStreamMessageProcessor(service, adapter, props, new Gson(), new ChatStreamTelemetry(OpenTelemetry.noop(), new SimpleMeterRegistry()));
        worker = new ChatStreamConsumerWorker(adapter, processor, props);
    }

    @AfterEach
    void tearDown() {
        if (adapter != null) {
            adapter.closeBlockingConnection();
        }
    }

    @Test
    void system_message_is_saved_checked_with_given_id_and_time_in_caller_transaction() {
        LocalDateTime at = LocalDateTime.of(2026, 10, 14, 9, 30, 15);
        Long saved = new TransactionTemplate(transactionManager).execute(status -> messagePort.saveSystemMessage(
                fixture.roomId(), 5001L, fixture.sellerId(), "예약이 취소되었습니다.", at));

        assertThat(saved).isEqualTo(5001L);
        assertThat(jdbc.queryForObject("SELECT message_type FROM tbl_chat_message WHERE message_id=?", String.class, 5001L)).isEqualTo("SYSTEM");
        assertThat(jdbc.queryForObject("SELECT checked FROM tbl_chat_message WHERE message_id=?", Boolean.class, 5001L)).isTrue();
        assertThat(jdbc.queryForObject("SELECT content FROM tbl_chat_message WHERE message_id=?", String.class, 5001L)).isEqualTo("예약이 취소되었습니다.");
        assertThat(jdbc.queryForObject("SELECT sender_id FROM tbl_chat_message WHERE message_id=?", Long.class, 5001L)).isEqualTo(fixture.sellerId());
        assertThat(jdbc.queryForObject("SELECT room_id FROM tbl_chat_message WHERE message_id=?", Long.class, 5001L)).isEqualTo(fixture.roomId());
        assertThat(jdbc.queryForObject("SELECT created_at FROM tbl_chat_message WHERE message_id=?", LocalDateTime.class, 5001L))
                .isEqualTo(at);
        assertThat(outboxCount()).isZero();
    }

    @Test
    void sequential_text_replay_preserves_checked() {
        publish(1001L, "TEXT");
        worker.consumeMessages();
        assertThat(messageCount(1001L)).isEqualTo(1);
        jdbc.update("UPDATE tbl_chat_message SET checked=true WHERE message_id=?", 1001L);
        publish(1001L, "TEXT");
        worker.consumeMessages();
        assertThat(jdbc.queryForObject("SELECT checked FROM tbl_chat_message WHERE message_id=?", Boolean.class, 1001L)).isTrue();
    }

    @Test
    void edited_text_replay_preserves_new_content() {
        publish(1011L, "TEXT");
        worker.consumeMessages();
        jdbc.update("UPDATE tbl_chat_message SET original_content=content, content='edited', edited_at=NOW() WHERE message_id=?", 1011L);

        publish(1011L, "TEXT");
        worker.consumeMessages();

        assertThat(jdbc.queryForObject("SELECT content FROM tbl_chat_message WHERE message_id=?", String.class, 1011L))
                .isEqualTo("edited");
        assertThat(messageCount(1011L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
    }

    @Test
    void deleted_message_replay_does_not_restore_message_or_image_links() {
        publish(1012L, "IMAGE");
        worker.consumeMessages();
        jdbc.update("DELETE FROM tbl_chat_message_image WHERE message_id=?", 1012L);
        jdbc.update("UPDATE tbl_chat_message SET deleted_at=NOW() WHERE message_id=?", 1012L);

        publish(1012L, "IMAGE");
        worker.consumeMessages();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tbl_chat_message WHERE message_id=? AND deleted_at IS NULL", Long.class, 1012L)).isZero();
        assertThat(linkCount(1012L)).isZero();
        assertThat(outboxCount()).isEqualTo(1);
        assertThat(redisTemplate.opsForStream().size(props.getDlqKey())).isZero();
    }

    @Test
    void mutation_service_updates_text_and_replay_keeps_edit() {
        Map<String, String> body = recentPayload(1013L, "TEXT");
        publish(body);
        worker.consumeMessages();

        var response = mutations.execute(buyer(), 1013L, "새 내용");
        publish(body);
        worker.consumeMessages();

        assertThat(response.content()).isEqualTo("새 내용");
        assertThat(jdbc.queryForObject("SELECT content FROM tbl_chat_message WHERE message_id=?", String.class, 1013L))
                .isEqualTo("새 내용");
        assertThat(jdbc.queryForObject("SELECT edited_at FROM tbl_chat_message WHERE message_id=?", java.sql.Timestamp.class, 1013L))
                .isNotNull();
        assertThat(events.mutations.get()).isEqualTo(1);
    }

    @Test
    void mutation_service_deletes_image_and_replay_keeps_it_hidden() {
        Map<String, String> body = recentPayload(1014L, "IMAGE");
        publish(body);
        worker.consumeMessages();

        mutations.execute(buyer(), 1014L);
        publish(body);
        worker.consumeMessages();

        assertThat(messages.findChatMessageByRoomIdWithCursorPaging(fixture.roomId(), null, null, 20))
                .extracting(message -> message.getId()).doesNotContain(1014L);
        assertThat(linkCount(1014L)).isZero();
        assertThat(redisTemplate.opsForStream().size(props.getDlqKey())).isZero();
        assertThatThrownBy(() -> mutations.execute(buyer(), 1014L))
                .isInstanceOf(team.startup.gwangsan.domain.chat.exception.NotFoundChatMessageException.class);
        assertThat(events.mutations.get()).isEqualTo(1);
    }

    @Test
    void mutation_service_rejects_wrong_author_expired_and_image_edit() {
        Map<String, String> text = recentPayload(1015L, "TEXT");
        publish(text);
        worker.consumeMessages();
        assertThatThrownBy(() -> mutations.execute(seller(), 1015L, "수정"))
                .isInstanceOf(GlobalException.class)
                .extracting("errorCode.status").isEqualTo(403);

        jdbc.update("UPDATE tbl_chat_message SET created_at=? WHERE message_id=?",
                java.sql.Timestamp.valueOf(LocalDateTime.now().minusHours(24).minusSeconds(1)), 1015L);
        assertThatThrownBy(() -> mutations.execute(buyer(), 1015L))
                .isInstanceOf(GlobalException.class)
                .extracting("errorCode.status").isEqualTo(409);

        publish(recentPayload(1016L, "IMAGE"));
        worker.consumeMessages();
        assertThatThrownBy(() -> mutations.execute(buyer(), 1016L, "수정"))
                .isInstanceOf(GlobalException.class)
                .extracting("errorCode.status").isEqualTo(400);
    }

    @Test
    void deleting_latest_message_restores_previous_head_and_unread_count() {
        publish(recentPayload(1017L, "TEXT"));
        worker.consumeMessages();
        publish(recentPayload(1018L, "TEXT"));
        worker.consumeMessages();
        assertThat(rooms.findRoomsByMemberId(fixture.sellerId()).getFirst().unreadMessageCount()).isEqualTo(2);

        mutations.execute(buyer(), 1018L);

        var room = rooms.findRoomsByMemberId(fixture.sellerId()).getFirst();
        assertThat(room.messageId()).isEqualTo(1017L);
        assertThat(room.unreadMessageCount()).isEqualTo(1);
    }

    @Test
    void deleting_only_message_clears_head_and_unread_count() {
        publish(recentPayload(1019L, "TEXT"));
        worker.consumeMessages();

        mutations.execute(buyer(), 1019L);

        var room = rooms.findRoomsByMemberId(fixture.sellerId()).getFirst();
        assertThat(room.messageId()).isNull();
        assertThat(room.unreadMessageCount()).isZero();
    }

    @Test
    void deleting_middle_message_keeps_head_and_decrements_unread_count() {
        for (long id : List.of(1020L, 1021L, 1022L)) {
            publish(recentPayload(id, "TEXT"));
            worker.consumeMessages();
        }

        mutations.execute(buyer(), 1021L);

        var room = rooms.findRoomsByMemberId(fixture.sellerId()).getFirst();
        assertThat(room.messageId()).isEqualTo(1022L);
        assertThat(room.unreadMessageCount()).isEqualTo(2);
    }

    @Test
    void concurrent_update_and_delete_leave_message_deleted() throws Exception {
        publish(recentPayload(1023L, "TEXT"));
        worker.consumeMessages();
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<?> update = executor.submit(() -> {
                await(start);
                try {
                    mutations.execute(buyer(), 1023L, "동시 수정");
                } catch (team.startup.gwangsan.domain.chat.exception.NotFoundChatMessageException ignored) {
                }
            });
            Future<?> delete = executor.submit(() -> {
                await(start);
                mutations.execute(buyer(), 1023L);
            });
            start.countDown();
            update.get(20, TimeUnit.SECONDS);
            delete.get(20, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT deleted_at FROM tbl_chat_message WHERE message_id=?", java.sql.Timestamp.class, 1023L))
                .isNotNull();
        assertThat(messages.findChatMessageByRoomIdWithCursorPaging(fixture.roomId(), null, null, 20))
                .extracting(ChatMessageJpaEntity::getId).doesNotContain(1023L);
    }

    @Test
    void sequential_image_replay_does_not_add_links() {
        publish(1002L, "IMAGE");
        worker.consumeMessages();
        assertThat(linkCount(1002L)).isEqualTo(1);
        for (int i = 0; i < 9; i++) publish(1002L, "IMAGE");
        worker.consumeMessages();
        assertThat(linkCount(1002L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
    }

    @Test
    void sequential_replay_does_not_publish_another_committed_notification() {
        publish(1003L, "TEXT");
        worker.consumeMessages();
        assertThat(outboxCount()).isEqualTo(1);
        for (int i = 0; i < 9; i++) publish(1003L, "TEXT");
        worker.consumeMessages();
        assertThat(messageCount(1003L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
    }

    @Test
    void eight_concurrent_stream_records_with_same_id_commit_once() throws Exception {
        for (int i = 0; i < 8; i++) publish(2001L, "IMAGE");
        processConcurrently();
        assertThat(messageCount(2001L)).isEqualTo(1);
        assertThat(linkCount(2001L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
        assertThat(pendingCount()).isZero();
        assertThat(redisTemplate.opsForStream().size(props.getRetryKey())).isZero();
        assertThat(redisTemplate.hasKey(props.getDlqKey())).isFalse();
    }

    @Test
    void different_ids_commit_independently() throws Exception {
        for (int i = 0; i < 8; i++) publish(2100L + i, "TEXT");
        processConcurrently();
        for (int i = 0; i < 8; i++) assertThat(messageCount(2100L + i)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(8);
        assertThat(pendingCount()).isZero();
    }

    @Test
    void conflicting_payloads_go_to_dlq_without_mutation_or_events() {
        publish(2200L, "IMAGE");
        worker.consumeMessages();
        for (Map<String, String> difference : List.of(
                Map.of("roomId", "999999"), Map.of("senderId", fixture.sellerId().toString()),
                Map.of("content", "different"), Map.of("messageType", "TEXT"),
                Map.of("createdAt", "1700000000124"), Map.of("imageIds", "[]"))) {
            Map<String, String> body = payload(2200L, "IMAGE");
            body.putAll(difference);
            publish(body);
        }
        worker.consumeMessages();
        assertThat(redisTemplate.opsForStream().size(props.getDlqKey())).isEqualTo(6);
        assertThat(redisTemplate.opsForStream().size(props.getRetryKey())).isZero();
        assertThat(messageCount(2200L)).isEqualTo(1);
        assertThat(linkCount(2200L)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT content FROM tbl_chat_message WHERE message_id=2200", String.class))
                .isEqualTo("message");
        assertThat(outboxCount()).isEqualTo(1);
        assertThat(pendingCount()).isZero();
    }

    @Test
    void replay_after_block_and_device_change_keeps_committed_result() {
        publish(2300L, "TEXT");
        worker.consumeMessages();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> entityManager.persist(
                MemberBlockJpaEntity.builder().blocker(entityManager.getReference(MemberJpaEntity.class, fixture.sellerId()))
                        .blocked(entityManager.getReference(MemberJpaEntity.class, fixture.buyerId())).build()));
        deviceTokens.deleteAll();
        publish(2300L, "TEXT");
        worker.consumeMessages();
        assertThat(messageCount(2300L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
        assertThat(redisTemplate.hasKey(props.getDlqKey())).isFalse();
        assertThat(pendingCount()).isZero();
    }

    @Test
    void hidden_states_survive_replay_in_both_directions() {
        LocalDateTime hiddenAt = LocalDateTime.of(2026, 1, 1, 12, 0);
        jdbc.update("UPDATE tbl_chat_room SET hidden_by_buyer_at=?, hidden_by_seller_at=? WHERE room_id=?",
                hiddenAt, hiddenAt.plusHours(1), fixture.roomId());
        deviceTokens.save(DeviceToken.builder().deviceId("buyer-device").userId(fixture.buyerId())
                .deviceToken("buyer-token").osType(OsType.IOS).build());
        for (int i = 0; i < 2; i++) {
            publish(2400L, "TEXT");
            Map<String, String> sellerMessage = payload(2401L, "TEXT");
            sellerMessage.put("senderId", fixture.sellerId().toString());
            publish(sellerMessage);
            worker.consumeMessages();
        }
        assertThat(messageCount(2400L)).isEqualTo(1);
        assertThat(messageCount(2401L)).isEqualTo(1);
        assertThat(outboxCount()).isZero();
        assertThat(jdbc.queryForObject("SELECT hidden_by_buyer_at FROM tbl_chat_room WHERE room_id=?",
                LocalDateTime.class, fixture.roomId())).isEqualTo(hiddenAt);
        assertThat(jdbc.queryForObject("SELECT hidden_by_seller_at FROM tbl_chat_room WHERE room_id=?",
                LocalDateTime.class, fixture.roomId())).isEqualTo(hiddenAt.plusHours(1));
    }

    @Test
    void failure_after_real_image_writes_rolls_back_everything_and_can_retry() {
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            saveImage(2500L);
            entityManager.flush();
            assertThat(linkCount(2500L)).isEqualTo(1);
            throw new IllegalStateException("injected failure after image flush");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(messageCount(2500L)).isZero();
        assertThat(linkCount(2500L)).isZero();
        assertThat(outboxCount()).isZero();
        saveImage(2500L);
        assertThat(messageCount(2500L)).isEqualTo(1);
        assertThat(linkCount(2500L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
    }

    @Test
    void concurrent_retry_acquires_first_processing_after_winner_rolls_back() throws Exception {
        CountDownLatch inserted = new CountDownLatch(1);
        CountDownLatch contenderStarted = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<?> winner = executor.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                saveImage(2600L);
                entityManager.flush();
                inserted.countDown();
                await(contenderStarted);
                status.setRollbackOnly();
            }));
            Future<?> contender = executor.submit(() -> {
                await(inserted);
                contenderStarted.countDown();
                saveImage(2600L);
            });
            winner.get(20, TimeUnit.SECONDS);
            contender.get(20, TimeUnit.SECONDS);
        }
        assertThat(messageCount(2600L)).isEqualTo(1);
        assertThat(linkCount(2600L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
    }

    @Test
    void committed_message_survives_real_ack_failure_and_new_consumer_claim() throws Exception {
        publish(2700L, "IMAGE");
        acl("-xack");
        try {
            worker.consumeMessages();
            assertThat(messageCount(2700L)).isEqualTo(1);
            assertThat(linkCount(2700L)).isEqualTo(1);
            assertThat(outboxCount()).isEqualTo(1);
            assertThat(pendingCount()).isEqualTo(1);
        } finally {
            acl("+xack");
        }
        ChatStreamRedisAdapter restarted = new ChatStreamRedisAdapter(redisTemplate, props, new Gson());
        restarted.init();
        ReflectionTestUtils.setField(restarted, "consumerName", "restarted-consumer");
        restarted.refreshStreamKeys();
        List<MapRecord<String, String, String>> claimed = restarted.claimIdleRecords(stream);
        assertThat(claimed).hasSize(1);
        assertThat(redisTemplate.opsForStream().pending(stream, props.getGroup(), Range.unbounded(), 10L)
                .iterator().next().getConsumerName()).isEqualTo("restarted-consumer");
        ChatStreamMessageProcessor restartedProcessor = new ChatStreamMessageProcessor(
                service, restarted, props, new Gson(), new ChatStreamTelemetry(OpenTelemetry.noop(), new SimpleMeterRegistry()));
        ChatStreamConsumerWorker restartedWorker = new ChatStreamConsumerWorker(restarted, restartedProcessor, props);
        restartedWorker.reclaimPendingMessages();
        assertThat(pendingCount()).isZero();
        assertThat(messageCount(2700L)).isEqualTo(1);
        assertThat(linkCount(2700L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
    }

    @Test
    void failed_dlq_handoff_leaves_original_pending_until_recovery() throws Exception {
        publish(2800L, "TEXT");
        worker.consumeMessages();
        Map<String, String> conflict = payload(2800L, "TEXT");
        conflict.put("content", "conflict");
        publish(conflict);
        acl("-xadd");
        try {
            worker.consumeMessages();
            assertThat(pendingCount()).isEqualTo(1);
            assertThat(redisTemplate.hasKey(props.getDlqKey())).isFalse();
        } finally {
            acl("+xadd");
        }
        worker.reclaimPendingMessages();
        assertThat(pendingCount()).isZero();
        assertThat(redisTemplate.opsForStream().size(props.getDlqKey())).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
    }

    @Test
    void failed_retry_handoff_leaves_original_pending_until_recovery() throws Exception {
        publish(2900L, "TEXT");
        SaveChatMessageUseCase failureAfterSave = command -> {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                service.execute(command);
                entityManager.flush();
                throw new IllegalStateException("injected transient failure");
            });
            return null;
        };
        ChatStreamMessageProcessor failingProcessor = new ChatStreamMessageProcessor(
                failureAfterSave, adapter, props, new Gson(), new ChatStreamTelemetry(OpenTelemetry.noop(), new SimpleMeterRegistry()));
        ChatStreamConsumerWorker failingWorker = new ChatStreamConsumerWorker(adapter, failingProcessor, props);
        acl("-xadd");
        try {
            failingWorker.consumeMessages();
            assertThat(messageCount(2900L)).isZero();
            assertThat(outboxCount()).isZero();
            assertThat(pendingCount()).isEqualTo(1);
            assertThat(redisTemplate.opsForStream().size(props.getRetryKey())).isZero();
        } finally {
            acl("+xadd");
        }
        worker.reclaimPendingMessages();
        assertThat(pendingCount()).isZero();
        assertThat(messageCount(2900L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
    }

    @Test
    void killed_database_connection_rolls_back_message_and_images() {
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            saveImage(3000L);
            entityManager.flush();
            Long connectionId = jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class);
            try {
                var result = mariadb.execInContainer("mariadb", "-uroot", "-p" + mariadb.getPassword(),
                        "-e", "KILL CONNECTION " + connectionId);
                assertThat(result.getExitCode()).isZero();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            jdbc.queryForObject("SELECT 1", Integer.class);
        })).isInstanceOf(RuntimeException.class);
        assertThat(messageCount(3000L)).isZero();
        assertThat(linkCount(3000L)).isZero();
        assertThat(outboxCount()).isZero();
        saveImage(3000L);
        assertThat(messageCount(3000L)).isEqualTo(1);
        assertThat(linkCount(3000L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
    }

    @Test
    void repeated_and_missing_image_ids_keep_existing_image_set_semantics() {
        Map<String, String> first = payload(3100L, "IMAGE");
        first.put("imageIds", "[" + fixture.imageId() + "," + fixture.imageId() + ",999999]");
        publish(first);
        worker.consumeMessages();
        publish(3100L, "IMAGE");
        worker.consumeMessages();
        assertThat(linkCount(3100L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
        assertThat(redisTemplate.hasKey(props.getDlqKey())).isFalse();
    }

    @Test
    void non_participant_sender_is_dead_lettered_without_saving() {
        Map<String, String> body = payload(3150L, "TEXT");
        body.put("senderId", fixture.outsiderId().toString());
        publish(body);
        worker.consumeMessages();
        assertThat(messageCount(3150L)).isZero();
        assertThat(outboxCount()).isZero();
        assertThat(redisTemplate.opsForStream().size(props.getDlqKey())).isEqualTo(1);
        assertThat(pendingCount()).isZero();
    }

    @Test
    void only_images_uploaded_by_sender_are_linked() {
        Map<String, String> body = payload(3160L, "IMAGE");
        body.put("imageIds", "[" + fixture.imageId() + "," + fixture.sellerImageId() + "]");
        publish(body);
        worker.consumeMessages();
        assertThat(messageCount(3160L)).isEqualTo(1);
        assertThat(linkCount(3160L)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT image_id FROM tbl_chat_message_image WHERE message_id=?",
                Long.class, 3160L)).isEqualTo(fixture.imageId());
    }

    @Test
    void blocked_first_processing_leaves_no_partial_message() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> entityManager.persist(
                MemberBlockJpaEntity.builder().blocker(entityManager.getReference(MemberJpaEntity.class, fixture.buyerId()))
                        .blocked(entityManager.getReference(MemberJpaEntity.class, fixture.sellerId())).build()));
        publish(3200L, "IMAGE");
        worker.consumeMessages();
        assertThat(messageCount(3200L)).isZero();
        assertThat(linkCount(3200L)).isZero();
        assertThat(outboxCount()).isZero();
        assertThat(redisTemplate.opsForStream().size(props.getDlqKey())).isEqualTo(1);
        assertThat(pendingCount()).isZero();
    }

    @Test
    void duplicate_after_stale_snapshot_reads_committed_images_and_checked() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assertThat(messageCount(3300L)).isZero();
            try (var executor = Executors.newSingleThreadExecutor()) {
                executor.submit(() -> {
                    saveImage(3300L);
                    jdbc.update("UPDATE tbl_chat_message SET checked=true WHERE message_id=3300");
                }).get(20, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            var replay = service.execute(new SaveChatMessageCommand(3300L, fixture.roomId(), fixture.buyerId(), "message",
                    List.of(fixture.imageId()), MessageType.IMAGE,
                    LocalDateTime.ofInstant(Instant.ofEpochMilli(1700000000123L), ZoneId.systemDefault())));
            assertThat(replay.checked()).isTrue();
            assertThat(replay.images()).hasSize(1);
            assertThat(replay.images().getFirst().imageId()).isEqualTo(fixture.imageId());
        });
        assertThat(outboxCount()).isEqualTo(1);
        assertThat(linkCount(3300L)).isEqualTo(1);
    }

    @Test
    void concurrent_conflicting_payloads_keep_one_winner_and_quarantine_losers() throws Exception {
        for (int i = 0; i < 8; i++) {
            Map<String, String> body = payload(3400L, "IMAGE");
            body.put("content", i % 2 == 0 ? "first variant" : "second variant");
            publish(body);
        }
        processConcurrently();
        assertThat(messageCount(3400L)).isEqualTo(1);
        assertThat(linkCount(3400L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
        assertThat(redisTemplate.opsForStream().size(props.getDlqKey())).isEqualTo(4);
        assertThat(redisTemplate.opsForStream().size(props.getRetryKey())).isZero();
        assertThat(pendingCount()).isZero();
    }

    @Test
    void image_null_content_replays_and_nonnull_content_conflicts() {
        Map<String, String> body = payload(3500L, "IMAGE");
        body.remove("content");
        publish(body);
        worker.consumeMessages();
        publish(body);
        worker.consumeMessages();
        assertThat(linkCount(3500L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
        assertThat(redisTemplate.opsForStream().size(props.getDlqKey())).isZero();
        body.put("content", "now has text");
        publish(body);
        worker.consumeMessages();
        assertThat(redisTemplate.opsForStream().size(props.getDlqKey())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT content FROM tbl_chat_message WHERE message_id=3500", String.class)).isNull();
        assertThat(outboxCount()).isEqualTo(1);
    }

    @Test
    void missing_member_or_room_leaves_no_partial_data() {
        Map<String, String> missingMember = payload(3600L, "IMAGE");
        missingMember.put("senderId", "999999");
        Map<String, String> missingRoom = payload(3601L, "IMAGE");
        missingRoom.put("roomId", "999999");
        publish(missingMember);
        publish(missingRoom);
        worker.consumeMessages();
        for (long id : List.of(3600L, 3601L)) {
            assertThat(messageCount(id)).isZero();
            assertThat(linkCount(id)).isZero();
        }
        assertThat(outboxCount()).isZero();
        assertThat(redisTemplate.opsForStream().size(props.getDlqKey())).isEqualTo(2);
        assertThat(pendingCount()).isZero();
    }

    @Test
    void same_message_id_from_legacy_room_and_partition_streams_saves_and_pushes_once() {
        String partitionStream = props.partitionKeyForRoom(fixture.roomId());
        worker.consumePartitionMessages(); // MKSTREAM 그룹 생성

        // 1) 새 파티션 경로 먼저, 옛 방별 경로 나중
        Map<String, String> firstBody = payload(4001L, "IMAGE");
        redisTemplate.opsForStream().add(StreamRecords.newRecord().in(partitionStream).ofMap(firstBody));
        publish(firstBody);

        worker.consumePartitionMessages();
        worker.consumeMessages();

        assertThat(messageCount(4001L)).isEqualTo(1);
        assertThat(linkCount(4001L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
        assertThat(pendingCount()).isZero();
        assertThat(redisTemplate.opsForStream().pending(partitionStream, props.getGroup()).getTotalPendingMessages()).isZero();
        assertThat(redisTemplate.opsForStream().size(props.getRetryKey())).isZero();
        assertThat(redisTemplate.hasKey(props.getDlqKey())).isFalse();

        // 2) 옛 방별 경로 먼저, 새 파티션 경로 나중
        Map<String, String> secondBody = payload(4002L, "TEXT");
        publish(secondBody);
        redisTemplate.opsForStream().add(StreamRecords.newRecord().in(partitionStream).ofMap(secondBody));

        worker.consumeMessages();
        worker.consumePartitionMessages();

        assertThat(messageCount(4002L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(2); // 4001L(1회) + 4002L(1회)
        assertThat(pendingCount()).isZero();
        assertThat(redisTemplate.opsForStream().pending(partitionStream, props.getGroup()).getTotalPendingMessages()).isZero();
        assertThat(redisTemplate.opsForStream().size(props.getRetryKey())).isZero();
        assertThat(redisTemplate.hasKey(props.getDlqKey())).isFalse();
    }

    @Test
    void concurrent_same_message_id_from_legacy_room_and_partition_streams_saves_and_pushes_once() throws Exception {
        String partitionStream = props.partitionKeyForRoom(fixture.roomId());
        worker.consumePartitionMessages(); // MKSTREAM 그룹 생성

        Map<String, String> body = payload(4003L, "IMAGE");
        publish(body);
        redisTemplate.opsForStream().add(StreamRecords.newRecord().in(partitionStream).ofMap(body));

        adapter.ensureGroupExists(stream);
        List<MapRecord<String, String, String>> legacyRecords = adapter.readMessages(stream);
        List<MapRecord<String, String, String>> partitionRecords = adapter.readPartitionMessages();
        assertThat(legacyRecords).hasSize(1);
        assertThat(partitionRecords).hasSize(1);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<?> legacyFuture = executor.submit(() -> {
                ready.countDown();
                await(start);
                processor.process(stream, legacyRecords.getFirst(), 0);
            });
            Future<?> partitionFuture = executor.submit(() -> {
                ready.countDown();
                await(start);
                processor.process(partitionStream, partitionRecords.getFirst(), 0);
            });
            await(ready);
            start.countDown();
            legacyFuture.get(20, TimeUnit.SECONDS);
            partitionFuture.get(20, TimeUnit.SECONDS);
        }

        assertThat(messageCount(4003L)).isEqualTo(1);
        assertThat(linkCount(4003L)).isEqualTo(1);
        assertThat(outboxCount()).isEqualTo(1);
        assertThat(pendingCount()).isZero();
        assertThat(redisTemplate.opsForStream().pending(partitionStream, props.getGroup()).getTotalPendingMessages()).isZero();
        assertThat(redisTemplate.opsForStream().size(props.getRetryKey())).isZero();
        assertThat(redisTemplate.hasKey(props.getDlqKey())).isFalse();
    }

    private void processConcurrently() throws Exception {
        adapter.ensureGroupExists(stream);
        List<MapRecord<String, String, String>> records = adapter.readMessages(stream);
        assertThat(records).hasSize(8);
        CountDownLatch ready = new CountDownLatch(8);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(8)) {
            List<Future<?>> futures = new ArrayList<>();
            for (MapRecord<String, String, String> record : records) futures.add(executor.submit(() -> {
                ready.countDown();
                await(start);
                processor.process(stream, record, 0);
            }));
            await(ready);
            start.countDown();
            for (Future<?> future : futures) future.get(20, TimeUnit.SECONDS);
        }
    }

    private void saveImage(long id) {
        service.execute(new SaveChatMessageCommand(id, fixture.roomId(), fixture.buyerId(), "message",
                List.of(fixture.imageId()), MessageType.IMAGE,
                LocalDateTime.ofInstant(Instant.ofEpochMilli(1700000000123L), ZoneId.systemDefault())));
    }

    private long pendingCount() {
        return redisTemplate.opsForStream().pending(stream, props.getGroup()).getTotalPendingMessages();
    }

    private void acl(String rule) throws Exception {
        var result = redis.execInContainer("redis-cli", "ACL", "SETUSER", "default", rule);
        assertThat(result.getExitCode()).isZero();
        assertThat(result.getStdout().trim()).isEqualTo("OK");
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void publish(long id, String type) {
        publish(payload(id, type));
    }

    private Map<String, String> payload(long id, String type) {
        return new LinkedHashMap<>(Map.of(
                "messageId", Long.toString(id), "roomId", fixture.roomId().toString(),
                "senderId", fixture.buyerId().toString(), "content", "message", "messageType", type,
                "createdAt", "1700000000123", "imageIds", "[" + fixture.imageId() + "]"));
    }

    private Map<String, String> recentPayload(long id, String type) {
        Map<String, String> body = payload(id, type);
        body.put("createdAt", Long.toString(System.currentTimeMillis()));
        return body;
    }

    private void publish(Map<String, String> body) {
        redisTemplate.opsForStream().add(StreamRecords.newRecord().in(stream).ofMap(body));
    }

    private int messageCount(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM tbl_chat_message WHERE message_id=?", Integer.class, id);
    }

    private int linkCount(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM tbl_chat_message_image WHERE message_id=?", Integer.class, id);
    }

    private int outboxCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM tbl_chat_push_outbox", Integer.class);
    }

    private MemberJpaEntity member(String name) {
        return MemberJpaEntity.builder().name(name).nickname(name).phoneNumber(name).password("pw")
                .role(MemberRole.ROLE_USER).status(MemberStatus.ACTIVE).build();
    }

    private ActorContext buyer() {
        return new ActorContext(fixture.buyerId(), ActorContext.Role.ROLE_USER);
    }

    private ActorContext seller() {
        return new ActorContext(fixture.sellerId(), ActorContext.Role.ROLE_USER);
    }

    private record Fixture(Long buyerId, Long sellerId, Long roomId, Long imageId, Long outsiderId, Long sellerImageId) { }
}
