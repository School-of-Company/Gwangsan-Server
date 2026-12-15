package team.startup.gwangsan.adapter.persistence.member;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MariaDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import team.startup.gwangsan.adapter.persistence.dong.DongJpaEntity;
import team.startup.gwangsan.adapter.persistence.place.HeadJpaEntity;
import team.startup.gwangsan.adapter.persistence.place.PlaceJpaEntity;
import team.startup.gwangsan.domain.member.model.MemberRole;
import team.startup.gwangsan.domain.member.model.MemberStatus;
import team.startup.gwangsan.infrastructure.config.QueryDslConfig;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 탈퇴 트랜잭션이 시작된 뒤 거래가 잔액을 바꾸고 커밋해도, 탈퇴 기록용 잔액은 그 거래를 반영해야 한다.
 * REPEATABLE READ 의 일반 SELECT 는 처음 스냅샷을 다시 읽으므로 잠금 읽기가 필요하다. 실제 MariaDB 로 검증한다.
 */
@DataJpaTest(properties = "spring.flyway.enabled=false")
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, MemberWithdrawalPersistenceAdapter.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("탈퇴 잔액 잠금 읽기 통합 테스트")
class MemberWithdrawalBalanceLockIntegrationTest {

    private static final int BALANCE = 10_000;
    private static final int TRADE = 500;

    @Container
    static final MariaDBContainer<?> mariadb = new MariaDBContainer<>("mariadb:11.4");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mariadb::getJdbcUrl);
        registry.add("spring.datasource.username", mariadb::getUsername);
        registry.add("spring.datasource.password", mariadb::getPassword);
        registry.add("spring.datasource.driver-class-name", mariadb::getDriverClassName);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
    }

    @Autowired private MemberWithdrawalPersistenceAdapter adapter;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PlatformTransactionManager transactionManager;

    @Nested
    @DisplayName("탈퇴 트랜잭션 도중 거래가 잔액을 바꾸고 커밋하면")
    class Describe_trade_committed_during_withdrawal {

        @Test
        @DisplayName("it_lockBalance 는 거래가 반영된 최신 잔액을 읽는다")
        void it_reads_balance_committed_by_concurrent_trade() throws Exception {
            long memberId = persistMember();
            CountDownLatch snapshotTaken = new CountDownLatch(1);
            CountDownLatch tradeCommitted = new CountDownLatch(1);

            CompletableFuture<int[]> withdrawal = CompletableFuture.supplyAsync(() ->
                    new TransactionTemplate(transactionManager).execute(status -> {
                        int before = balanceOf(memberId); // 탈퇴 트랜잭션 스냅샷을 잡는다.
                        snapshotTaken.countDown();
                        await(tradeCommitted);
                        return new int[]{before, balanceOf(memberId), adapter.lockBalance(memberId)};
                    }));

            await(snapshotTaken);
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> jdbcTemplate.update(
                    "UPDATE tbl_member_detail SET gwangsan = gwangsan + ? WHERE member_id = ?", TRADE, memberId));
            tradeCommitted.countDown();

            int[] reads = withdrawal.get(30, TimeUnit.SECONDS);
            assertThat(reads[0]).isEqualTo(BALANCE);
            assertThat(reads[1]).as("일반 SELECT 는 옛 스냅샷을 본다").isEqualTo(BALANCE);
            assertThat(reads[2]).isEqualTo(BALANCE + TRADE);
        }
    }

    private int balanceOf(long memberId) {
        return jdbcTemplate.queryForObject(
                "SELECT gwangsan FROM tbl_member_detail WHERE member_id = ?", Integer.class, memberId);
    }

    private long persistMember() {
        return new TransactionTemplate(transactionManager).execute(status -> {
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            HeadJpaEntity head = new HeadJpaEntity("본부" + suffix);
            em.persist(head);
            PlaceJpaEntity place = PlaceJpaEntity.builder().name("지점" + suffix).head(head).build();
            em.persist(place);
            DongJpaEntity dong = DongJpaEntity.builder().name("동" + suffix).build();
            em.persist(dong);
            MemberJpaEntity member = MemberJpaEntity.builder().name(suffix).nickname(suffix).phoneNumber(suffix)
                    .password("test-password").role(MemberRole.ROLE_USER).status(MemberStatus.ACTIVE).build();
            em.persist(member);
            em.persist(MemberDetailJpaEntity.builder().member(member).dong(dong).gwangsan(BALANCE)
                    .place(place).light(0).description("소개").build());
            em.flush();
            return member.getId();
        });
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }
}
