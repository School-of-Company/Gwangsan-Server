package team.startup.gwangsan.application.member.service;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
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
import team.startup.gwangsan.adapter.persistence.member.GwangsanBalancePersistenceAdapter;
import team.startup.gwangsan.adapter.persistence.member.MemberDetailJpaEntity;
import team.startup.gwangsan.adapter.persistence.member.MemberJpaEntity;
import team.startup.gwangsan.adapter.persistence.place.HeadJpaEntity;
import team.startup.gwangsan.adapter.persistence.place.PlaceJpaEntity;
import team.startup.gwangsan.adapter.persistence.post.Product;
import team.startup.gwangsan.adapter.persistence.trade.TradeCancelJpaEntity;
import team.startup.gwangsan.adapter.persistence.trade.TradeCompleteJpaEntity;
import team.startup.gwangsan.application.member.data.BalanceMismatch;
import team.startup.gwangsan.application.member.data.ReconcileResult;
import team.startup.gwangsan.application.member.data.ReconcileRule;
import team.startup.gwangsan.application.member.port.in.ChangeGwangsanUseCase;
import team.startup.gwangsan.application.member.port.in.ReconcileGwangsanUseCase;
import team.startup.gwangsan.domain.member.model.GwangsanLedgerType;
import team.startup.gwangsan.domain.member.model.MemberRole;
import team.startup.gwangsan.domain.member.model.MemberStatus;
import team.startup.gwangsan.domain.post.model.Mode;
import team.startup.gwangsan.domain.post.model.ProductStatus;
import team.startup.gwangsan.domain.post.model.Type;
import team.startup.gwangsan.domain.trade.model.TradeCancelStatus;
import team.startup.gwangsan.domain.trade.model.TradeStatus;
import team.startup.gwangsan.infrastructure.config.QueryDslConfig;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 대사 규칙(R1~R7)은 MariaDB native 쿼리(윈도우 함수 등)로 동작하므로 실제 MariaDB 11.4 에서 검증한다. */
@DataJpaTest(properties = "spring.flyway.enabled=false")
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, ChangeGwangsanService.class, ReconcileGwangsanService.class, GwangsanBalancePersistenceAdapter.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("ReconcileGwangsanService 통합 테스트 (R1~R7)")
class ReconcileGwangsanServiceIntegrationTest {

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

    @Autowired private ChangeGwangsanUseCase changeGwangsanUseCase;
    @Autowired private ReconcileGwangsanUseCase reconcileGwangsanUseCase;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PlatformTransactionManager transactionManager;

    /** 대사는 전체 테이블을 보므로 테스트마다 관련 테이블을 비운다. */
    @BeforeEach
    void clean() {
        jdbcTemplate.execute("SET FOREIGN_KEY_CHECKS = 0");
        jdbcTemplate.update("DELETE FROM tbl_gwangsan_ledger");
        jdbcTemplate.update("DELETE FROM tbl_gwangsan_ledger_orphan_baseline");
        jdbcTemplate.update("DELETE FROM tbl_trade_cancel");
        jdbcTemplate.update("DELETE FROM tbl_trade_complete");
        jdbcTemplate.update("DELETE FROM tbl_product");
        jdbcTemplate.update("DELETE FROM tbl_member_detail");
        jdbcTemplate.update("DELETE FROM tbl_member");
        jdbcTemplate.execute("SET FOREIGN_KEY_CHECKS = 1");
    }

    @Nested
    @DisplayName("R1 (BALANCE_MATCHES_LEDGER) 은")
    class Describe_R1 {

        @Test
        @DisplayName("원장을 거치지 않고 잔액이 바뀐 회원을 잡는다")
        void it_detects_balance_mismatch() {
            long from = persistMember(0);
            long to = persistMember(0);
            long tradeId = persistTrade(from, to, TradeStatus.COMPLETED, LocalDateTime.now());
            tx(() -> {
                changeGwangsanUseCase.credit(from, 3_000, GwangsanLedgerType.SIGNUP_REWARD, from);
                changeGwangsanUseCase.transfer(from, to, 1_000, GwangsanLedgerType.TRADE_COMPLETE, tradeId);
            });
            jdbcTemplate.update("UPDATE tbl_member_detail SET gwangsan = gwangsan + 1 WHERE member_id = ?", to);

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.balanceMismatches()).containsExactly(new BalanceMismatch(to, 1_001, 1_000));
            assertThat(result.violationCount(ReconcileRule.BALANCE_MATCHES_LEDGER)).isEqualTo(1);
        }

        @Test
        @DisplayName("모든 잔액이 원장 합과 같으면 0건이다")
        void it_passes_when_consistent() {
            long from = persistMember(0);
            long to = persistMember(0);
            long tradeId = persistTrade(from, to, TradeStatus.COMPLETED, LocalDateTime.now());
            tx(() -> {
                changeGwangsanUseCase.credit(from, 3_000, GwangsanLedgerType.SIGNUP_REWARD, from);
                changeGwangsanUseCase.transfer(from, to, 1_000, GwangsanLedgerType.TRADE_COMPLETE, tradeId);
                changeGwangsanUseCase.adjust(to, -5_000);
            });

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.balanceMismatches()).isEmpty();
            assertThat(result.hasViolations()).isFalse();
        }
    }

    @Nested
    @DisplayName("R2 (BALANCE_AFTER_CONTINUITY) 은")
    class Describe_R2 {

        @Test
        @DisplayName("balance_after 연속성이 깨지면 위반을 잡는다")
        void it_detects_broken_balance_after() {
            long member = persistMember(0);
            tx(() -> {
                changeGwangsanUseCase.credit(member, 3_000, GwangsanLedgerType.SIGNUP_REWARD, member);
                changeGwangsanUseCase.adjust(member, 500);
            });
            jdbcTemplate.update(
                    "UPDATE tbl_gwangsan_ledger SET balance_after = 9999 WHERE member_id = ? AND type = 'ADMIN_ADJUST'",
                    member);

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            // R2-a(마지막 행 != 현재 잔액) + R2-b(직전 + amount != balance_after) 모두 잡힌다.
            assertThat(result.violationCount(ReconcileRule.BALANCE_AFTER_CONTINUITY)).isGreaterThanOrEqualTo(1);
        }

        @Test
        @DisplayName("balance_after 가 연속적이면 0건이다")
        void it_passes_when_continuous() {
            long member = persistMember(0);
            tx(() -> {
                changeGwangsanUseCase.credit(member, 3_000, GwangsanLedgerType.SIGNUP_REWARD, member);
                changeGwangsanUseCase.adjust(member, -1_000);
                changeGwangsanUseCase.adjust(member, 500);
            });

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.violationCount(ReconcileRule.BALANCE_AFTER_CONTINUITY)).isZero();
        }
    }

    @Nested
    @DisplayName("R3 (TRANSFER_ZERO_SUM) 은")
    class Describe_R3 {

        @Test
        @DisplayName("이체 원장이 1행만 있거나 합이 0 이 아니면 위반을 잡는다")
        void it_detects_unbalanced_transfer() {
            long buyer = persistMember(0);
            long seller = persistMember(0);
            long tradeId = persistTrade(buyer, seller, TradeStatus.COMPLETED, LocalDateTime.now());
            tx(() -> {
                changeGwangsanUseCase.credit(buyer, 5_000, GwangsanLedgerType.SIGNUP_REWARD, buyer);
                changeGwangsanUseCase.transfer(buyer, seller, 1_000, GwangsanLedgerType.TRADE_COMPLETE, tradeId);
            });
            jdbcTemplate.update(
                    "DELETE FROM tbl_gwangsan_ledger WHERE type = 'TRADE_COMPLETE' AND ref_id = ? AND member_id = ?",
                    tradeId, seller);

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.violationCount(ReconcileRule.TRANSFER_ZERO_SUM)).isEqualTo(1);
        }

        @Test
        @DisplayName("이체 원장이 2행이고 합이 0 이면 0건이다")
        void it_passes_when_zero_sum_pair() {
            long buyer = persistMember(0);
            long seller = persistMember(0);
            long tradeId = persistTrade(buyer, seller, TradeStatus.COMPLETED, LocalDateTime.now());
            tx(() -> {
                changeGwangsanUseCase.credit(buyer, 5_000, GwangsanLedgerType.SIGNUP_REWARD, buyer);
                changeGwangsanUseCase.transfer(buyer, seller, 1_000, GwangsanLedgerType.TRADE_COMPLETE, tradeId);
            });

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.violationCount(ReconcileRule.TRANSFER_ZERO_SUM)).isZero();
        }
    }

    @Nested
    @DisplayName("R4 (TRADE_LEDGER_BIJECTION) 은")
    class Describe_R4 {

        @Test
        @DisplayName("완료 거래에 원장이 없거나 승인된 철회에 원장이 없으면 위반을 잡는다")
        void it_detects_trade_or_cancel_missing_ledger() {
            long buyer = persistMember(0);
            long seller = persistMember(0);
            long tradeId = persistTrade(buyer, seller, TradeStatus.ROLLED_BACK, LocalDateTime.now());
            persistCancel(tradeId, buyer, TradeCancelStatus.APPROVED);

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            // 완료 거래 누락 1건 + 승인 철회 누락 1건 = 2건
            assertThat(result.violationCount(ReconcileRule.TRADE_LEDGER_BIJECTION)).isEqualTo(2);
        }

        @Test
        @DisplayName("거래와 철회가 원장과 1:1 로 대응하면 0건이다")
        void it_passes_when_bijective() {
            long buyer = persistMember(0);
            long seller = persistMember(0);
            long tradeId = persistTrade(buyer, seller, TradeStatus.ROLLED_BACK, LocalDateTime.now());
            long cancelId = persistCancel(tradeId, buyer, TradeCancelStatus.APPROVED);
            tx(() -> {
                changeGwangsanUseCase.credit(buyer, 5_000, GwangsanLedgerType.SIGNUP_REWARD, buyer);
                changeGwangsanUseCase.transfer(buyer, seller, 1_000, GwangsanLedgerType.TRADE_COMPLETE, tradeId);
                changeGwangsanUseCase.transfer(seller, buyer, 1_000, GwangsanLedgerType.TRADE_CANCEL, cancelId);
            });

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.violationCount(ReconcileRule.TRADE_LEDGER_BIJECTION)).isZero();
        }
    }

    @Nested
    @DisplayName("R5 (CANCEL_AMOUNT_MATCHES_COMPLETE) 은")
    class Describe_R5 {

        @Test
        @DisplayName("철회 환불액이 완료 원장 금액과 다르면 위반을 잡는다")
        void it_detects_cancel_amount_mismatch() {
            long buyer = persistMember(0);
            long seller = persistMember(0);
            long tradeId = persistTrade(buyer, seller, TradeStatus.ROLLED_BACK, LocalDateTime.now());
            long cancelId = persistCancel(tradeId, buyer, TradeCancelStatus.APPROVED);
            tx(() -> {
                changeGwangsanUseCase.credit(buyer, 5_000, GwangsanLedgerType.SIGNUP_REWARD, buyer);
                changeGwangsanUseCase.transfer(buyer, seller, 1_000, GwangsanLedgerType.TRADE_COMPLETE, tradeId);
                changeGwangsanUseCase.transfer(seller, buyer, 2_500, GwangsanLedgerType.TRADE_CANCEL, cancelId);
            });

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.violationCount(ReconcileRule.CANCEL_AMOUNT_MATCHES_COMPLETE)).isEqualTo(1);
        }

        @Test
        @DisplayName("철회 환불액과 완료 원장 금액이 같으면 0건이다")
        void it_passes_when_amounts_match() {
            long buyer = persistMember(0);
            long seller = persistMember(0);
            long tradeId = persistTrade(buyer, seller, TradeStatus.ROLLED_BACK, LocalDateTime.now());
            long cancelId = persistCancel(tradeId, buyer, TradeCancelStatus.APPROVED);
            tx(() -> {
                changeGwangsanUseCase.credit(buyer, 5_000, GwangsanLedgerType.SIGNUP_REWARD, buyer);
                changeGwangsanUseCase.transfer(buyer, seller, 1_000, GwangsanLedgerType.TRADE_COMPLETE, tradeId);
                changeGwangsanUseCase.transfer(seller, buyer, 1_000, GwangsanLedgerType.TRADE_CANCEL, cancelId);
            });

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.violationCount(ReconcileRule.CANCEL_AMOUNT_MATCHES_COMPLETE)).isZero();
        }
    }

    @Nested
    @DisplayName("R6 (TOTAL_SUPPLY_CONSERVATION) 은")
    class Describe_R6 {

        @Test
        @DisplayName("WITHDRAWAL 원장 없이 회원 상세가 사라지면 총량 불일치를 잡는다")
        void it_detects_unrecorded_withdrawal_supply_leak() {
            long member = persistMember(0);
            tx(() -> changeGwangsanUseCase.credit(member, 10_000, GwangsanLedgerType.SIGNUP_REWARD, member));
            jdbcTemplate.update("DELETE FROM tbl_member_detail WHERE member_id = ?", member);

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.violationCount(ReconcileRule.TOTAL_SUPPLY_CONSERVATION)).isEqualTo(1);
        }

        @Test
        @DisplayName("탈퇴(WITHDRAWAL)와 재가입(REJOIN_RESTORE) 및 V15 고아 기준선이 있으면 0건이다")
        void it_passes_with_withdrawal_rejoin_and_legacy_orphan_baseline() {
            // 1. V15 이전 과거 탈퇴 회원 (고아 원장 + 기준선 등록)
            jdbcTemplate.update("""
                    INSERT INTO tbl_gwangsan_ledger (member_id, amount, balance_after, type, ref_id, created_at)
                    VALUES (9001, 166000, 166000, 'OPENING_BALANCE', 9001, NOW(6))
                    """);
            jdbcTemplate.update(
                    "INSERT INTO tbl_gwangsan_ledger_orphan_baseline (member_id, recorded_at) VALUES (9001, NOW(6))");

            // 2. V15 이후 정상 탈퇴 (WITHDRAWAL 기록 후 상세 삭제) + 재가입 (REJOIN_RESTORE)
            long withdrawn = persistMember(0);
            tx(() -> changeGwangsanUseCase.credit(withdrawn, 7_000, GwangsanLedgerType.SIGNUP_REWARD, withdrawn));
            jdbcTemplate.update("""
                    INSERT INTO tbl_gwangsan_ledger (member_id, amount, balance_after, type, ref_id, created_at)
                    VALUES (?, -7000, 0, 'WITHDRAWAL', ?, NOW(6))
                    """, withdrawn, withdrawn);
            jdbcTemplate.update("DELETE FROM tbl_member_detail WHERE member_id = ?", withdrawn);

            long rejoined = persistMember(0);
            tx(() -> changeGwangsanUseCase.credit(rejoined, 7_000, GwangsanLedgerType.REJOIN_RESTORE, rejoined));

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.violationCount(ReconcileRule.TOTAL_SUPPLY_CONSERVATION)).isZero();
            assertThat(result.hasViolations()).isFalse();
        }

        @Test
        @DisplayName("기준선 회원이 V14 이후 다른 회원과 거래한 뒤 탈퇴해도 R6 이 0건이다")
        void it_passes_when_baseline_member_traded_with_active_member_before_withdrawal() {
            long baselineMember = persistMember(0);
            long activeMember = persistMember(0);
            long tradeId = persistTrade(baselineMember, activeMember, TradeStatus.COMPLETED, LocalDateTime.now());
            tx(() -> {
                changeGwangsanUseCase.credit(baselineMember, 10_000, GwangsanLedgerType.OPENING_BALANCE, baselineMember);
                changeGwangsanUseCase.credit(activeMember, 5_000, GwangsanLedgerType.OPENING_BALANCE, activeMember);
                changeGwangsanUseCase.transfer(baselineMember, activeMember, 1_000, GwangsanLedgerType.TRADE_COMPLETE, tradeId);
            });
            // V15 이전 탈퇴: WITHDRAWAL 원장 없이 상세만 삭제되고 기준선 테이블에 등록됨
            jdbcTemplate.update("DELETE FROM tbl_member_detail WHERE member_id = ?", baselineMember);
            jdbcTemplate.update(
                    "INSERT INTO tbl_gwangsan_ledger_orphan_baseline (member_id, recorded_at) VALUES (?, NOW(6))",
                    baselineMember);

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.violationCount(ReconcileRule.TOTAL_SUPPLY_CONSERVATION)).isZero();
            assertThat(result.hasViolations()).isFalse();
        }
    }

    @Nested
    @DisplayName("R7 (LEDGER_FORMAT_VALID) 은")
    class Describe_R7 {

        @Test
        @DisplayName("허용되지 않은 0원 행이나 ref_id 누락, 잘못된 type 이 있으면 위반을 잡는다")
        void it_detects_format_violations() {
            long member = persistMember(0);
            // 1. ADMIN_ADJUST amount=0 (비허용)
            jdbcTemplate.update("""
                    INSERT INTO tbl_gwangsan_ledger (member_id, amount, balance_after, type, ref_id, created_at)
                    VALUES (?, 0, 0, 'ADMIN_ADJUST', NULL, NOW(6))
                    """, member);
            // 2. SIGNUP_REWARD ref_id != member_id
            jdbcTemplate.update("""
                    INSERT INTO tbl_gwangsan_ledger (member_id, amount, balance_after, type, ref_id, created_at)
                    VALUES (?, 1000, 1000, 'SIGNUP_REWARD', ?, NOW(6))
                    """, member, member + 1);
            // 3. ADMIN_ADJUST 외 유형의 ref_id NULL
            jdbcTemplate.update("""
                    INSERT INTO tbl_gwangsan_ledger (member_id, amount, balance_after, type, ref_id, created_at)
                    VALUES (?, 500, 1500, 'TRADE_COMPLETE', NULL, NOW(6))
                    """, member);

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.violationCount(ReconcileRule.LEDGER_FORMAT_VALID)).isEqualTo(3);
        }

        @Test
        @DisplayName("금액 0 인 OPENING_BALANCE 와 SIGNUP_REWARD 는 정상으로 허용한다")
        void it_allows_zero_amount_opening_balance_and_signup_reward() {
            long m1 = persistMember(0);
            long m2 = persistMember(0);
            jdbcTemplate.update("""
                    INSERT INTO tbl_gwangsan_ledger (member_id, amount, balance_after, type, ref_id, created_at)
                    VALUES (?, 0, 0, 'OPENING_BALANCE', ?, NOW(6)),
                           (?, 0, 0, 'SIGNUP_REWARD', ?, NOW(6))
                    """, m1, m1, m2, m2);

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.violationCount(ReconcileRule.LEDGER_FORMAT_VALID)).isZero();
            assertThat(result.hasViolations()).isFalse();
        }

        @Test
        @DisplayName("0광산 거래의 TRADE_COMPLETE 와 TRADE_CANCEL 은 정상 0건이다")
        void it_allows_zero_amount_trade_complete_and_cancel() {
            long buyer = persistMember(0);
            long seller = persistMember(0);
            long tradeId = persistTrade(buyer, seller, TradeStatus.ROLLED_BACK, LocalDateTime.now());
            long cancelId = persistCancel(tradeId, buyer, TradeCancelStatus.APPROVED);
            tx(() -> {
                changeGwangsanUseCase.transfer(buyer, seller, 0, GwangsanLedgerType.TRADE_COMPLETE, tradeId);
                changeGwangsanUseCase.transfer(seller, buyer, 0, GwangsanLedgerType.TRADE_CANCEL, cancelId);
            });

            ReconcileResult result = tx(() -> reconcileGwangsanUseCase.execute());

            assertThat(result.violationCount(ReconcileRule.LEDGER_FORMAT_VALID)).isZero();
            assertThat(result.violationCount(ReconcileRule.CANCEL_AMOUNT_MATCHES_COMPLETE)).isZero();
            assertThat(result.hasViolations()).isFalse();
        }
    }

    private <T> T tx(java.util.function.Supplier<T> body) {
        return new TransactionTemplate(transactionManager).execute(status -> body.get());
    }

    private void tx(Runnable body) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> body.run());
    }

    private long persistMember(int gwangsan) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            HeadJpaEntity head = new HeadJpaEntity("본부" + suffix);
            em.persist(head);
            PlaceJpaEntity place = PlaceJpaEntity.builder().name("지점" + suffix).head(head).build();
            em.persist(place);
            DongJpaEntity dong = DongJpaEntity.builder().name("동" + suffix).build();
            em.persist(dong);
            MemberJpaEntity member = MemberJpaEntity.builder().name(suffix).nickname(suffix).phoneNumber(suffix)
                    .password("pw").role(MemberRole.ROLE_USER).status(MemberStatus.ACTIVE).build();
            em.persist(member);
            em.persist(MemberDetailJpaEntity.builder().member(member).dong(dong).place(place)
                    .gwangsan(gwangsan).light(0).description("소개").build());
            em.flush();
            return member.getId();
        });
    }

    private long persistTrade(long buyerId, long sellerId, TradeStatus status, LocalDateTime completedAt) {
        return new TransactionTemplate(transactionManager).execute(txStatus -> {
            MemberJpaEntity buyer = em.getReference(MemberJpaEntity.class, buyerId);
            MemberJpaEntity seller = em.getReference(MemberJpaEntity.class, sellerId);
            Product product = Product.builder().member(seller).title("상품").description("설명")
                    .gwangsan(1_000).type(Type.SERVICE).mode(Mode.GIVER).status(ProductStatus.COMPLETED).build();
            em.persist(product);
            TradeCompleteJpaEntity trade = TradeCompleteJpaEntity.builder()
                    .product(product).buyer(buyer).seller(seller).status(status).requestedBySeller(true).build();
            trade.updateCompletedAt(completedAt);
            em.persist(trade);
            em.flush();
            return trade.getId();
        });
    }

    private long persistCancel(long tradeId, long requesterId, TradeCancelStatus status) {
        return new TransactionTemplate(transactionManager).execute(txStatus -> {
            TradeCompleteJpaEntity trade = em.getReference(TradeCompleteJpaEntity.class, tradeId);
            MemberJpaEntity requester = em.getReference(MemberJpaEntity.class, requesterId);
            TradeCancelJpaEntity cancel = TradeCancelJpaEntity.builder()
                    .tradeComplete(trade).member(requester).reason("사유").status(status).build();
            em.persist(cancel);
            em.flush();
            return cancel.getId();
        });
    }
}
