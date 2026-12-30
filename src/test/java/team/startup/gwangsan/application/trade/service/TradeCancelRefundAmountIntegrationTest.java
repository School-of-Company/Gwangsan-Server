package team.startup.gwangsan.application.trade.service;

import jakarta.persistence.EntityManager;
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
import team.startup.gwangsan.adapter.persistence.chat.ChatMessageJpaEntity;
import team.startup.gwangsan.adapter.persistence.chat.ChatRoomJpaEntity;
import team.startup.gwangsan.adapter.persistence.dong.DongJpaEntity;
import team.startup.gwangsan.adapter.persistence.member.MemberDetailJpaEntity;
import team.startup.gwangsan.adapter.persistence.member.MemberJpaEntity;
import team.startup.gwangsan.adapter.persistence.notification.DeviceTokenRepository;
import team.startup.gwangsan.adapter.persistence.place.HeadJpaEntity;
import team.startup.gwangsan.adapter.persistence.place.PlaceJpaEntity;
import team.startup.gwangsan.adapter.persistence.post.Product;
import team.startup.gwangsan.application.post.data.UpdateProductCommand;
import team.startup.gwangsan.application.post.port.out.ProductImageAssetPort;
import team.startup.gwangsan.application.post.service.UpdateProductService;
import team.startup.gwangsan.application.trade.TradeIntegrationWiring;
import team.startup.gwangsan.application.trade.data.ApproveTradeCancelCommand;
import team.startup.gwangsan.application.trade.data.RequestTradeCancelCommand;
import team.startup.gwangsan.application.trade.data.TradeCompletionCommand;
import team.startup.gwangsan.domain.chat.model.MessageType;
import team.startup.gwangsan.domain.member.model.MemberRole;
import team.startup.gwangsan.domain.member.model.MemberStatus;
import team.startup.gwangsan.domain.post.exception.ProductNotEditableException;
import team.startup.gwangsan.domain.post.model.Mode;
import team.startup.gwangsan.domain.post.model.ProductStatus;
import team.startup.gwangsan.domain.post.model.Type;
import team.startup.gwangsan.infrastructure.config.QueryDslConfig;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 거래 완료 후 상품 가격이 바뀌어도 거래 철회 환불액은 완료 원장(TRADE_COMPLETE)에 기록된 금액을 써야 한다.
 */
@DataJpaTest(properties = "spring.flyway.enabled=false")
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({QueryDslConfig.class, TradeIntegrationWiring.class, UpdateProductService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("거래 철회 환불액 완료 원장 기준 통합 테스트")
class TradeCancelRefundAmountIntegrationTest {

    private static final int INITIAL_BALANCE = 10_000;
    private static final int ORIGINAL_PRICE = 3_000;
    private static final int UPDATED_PRICE = 8_000;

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

    @MockitoBean private DeviceTokenRepository deviceTokenRepository;
    @MockitoBean private ProductImageAssetPort productImageAssetPort;
    @MockitoBean private team.startup.gwangsan.application.post.port.out.TradeStatusPort postTradeStatusPort;

    @Autowired private RequestTradeCompletionService requestTradeCompletionService;
    @Autowired private UpdateProductService updateProductService;
    @Autowired private RequestTradeCancelService requestTradeCancelService;
    @Autowired private ApproveTradeCancelService approveTradeCancelService;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("완료 후 상품 가격을 수정하고 철회해도 완료 원장 금액으로 환불된다")
    void it_refunds_completed_ledger_amount_even_after_product_price_update() {
        Fixture f = fixture(ORIGINAL_PRICE, 10_001L);

        // 1. 거래 완료 (3,000 광산: buyer -3,000, seller +3,000)
        requestTradeCompletionService.execute(new TradeCompletionCommand(f.buyerId, f.productId, f.sellerId));
        requestTradeCompletionService.execute(new TradeCompletionCommand(f.sellerId, f.productId, f.buyerId));
        assertThat(gwangsanOf(f.buyerId)).isEqualTo(INITIAL_BALANCE - ORIGINAL_PRICE);
        assertThat(gwangsanOf(f.sellerId)).isEqualTo(INITIAL_BALANCE + ORIGINAL_PRICE);

        // 2. 완료된 상품은 수정 API 로 가격을 바꿀 수 없다
        assertThatThrownBy(() -> updateProductService.execute(new UpdateProductCommand(
                f.sellerId, f.productId, Type.SERVICE, Mode.GIVER, "수정된 상품", "설명", UPDATED_PRICE, List.of())))
                .isInstanceOf(ProductNotEditableException.class);
        assertThat(jdbc.queryForObject("SELECT gwangsan FROM tbl_product WHERE product_id = ?", Integer.class, f.productId))
                .isEqualTo(ORIGINAL_PRICE);

        // 수정 제한 이전에 바뀐 데이터처럼 현재가가 완료 금액과 달라도 원장 금액이 우선해야 한다
        changePriceDirectly(f.productId, UPDATED_PRICE);
        assertThat(jdbc.queryForObject("SELECT gwangsan FROM tbl_product WHERE product_id = ?", Integer.class, f.productId))
                .isEqualTo(UPDATED_PRICE);

        // 3. 거래 철회 요청 및 승인
        requestTradeCancelService.execute(new RequestTradeCancelCommand(f.sellerId, f.productId, "철회 사유", List.of()));
        long cancelId = jdbc.queryForObject(
                "SELECT trade_cancel_id FROM tbl_trade_cancel WHERE status = 'PENDING' AND member_id = ?",
                Long.class, f.sellerId);
        approveTradeCancelService.execute(new ApproveTradeCancelCommand(cancelId, (buyerId, sellerId) -> {}));

        // 4. 환불액은 수정된 가격(8,000)이 아니라 완료 시 이동한 원장 금액(3,000)이어야 한다
        assertThat(gwangsanOf(f.buyerId)).isEqualTo(INITIAL_BALANCE);
        assertThat(gwangsanOf(f.sellerId)).isEqualTo(INITIAL_BALANCE);
        Integer refundedAmount = jdbc.queryForObject(
                "SELECT amount FROM tbl_gwangsan_ledger WHERE type = 'TRADE_CANCEL' AND ref_id = ? AND member_id = ?",
                Integer.class, cancelId, f.buyerId);
        assertThat(refundedAmount).isEqualTo(ORIGINAL_PRICE);
    }

    @Test
    @DisplayName("0광산 거래 완료 후 상품 가격을 수정하고 철회해도 0광산으로 환불된다")
    void it_refunds_zero_when_zero_gwangsan_trade_is_cancelled_after_price_update() {
        Fixture f = fixture(0, 20_001L);

        // 1. 0광산 거래 완료
        requestTradeCompletionService.execute(new TradeCompletionCommand(f.buyerId, f.productId, f.sellerId));
        requestTradeCompletionService.execute(new TradeCompletionCommand(f.sellerId, f.productId, f.buyerId));
        assertThat(gwangsanOf(f.buyerId)).isEqualTo(INITIAL_BALANCE);
        assertThat(gwangsanOf(f.sellerId)).isEqualTo(INITIAL_BALANCE);

        // 2. 완료된 상품은 수정 API 로 가격을 바꿀 수 없다. 수정 제한 이전 데이터처럼 현재가만 0 -> 8,000 으로 바꾼다
        assertThatThrownBy(() -> updateProductService.execute(new UpdateProductCommand(
                f.sellerId, f.productId, Type.SERVICE, Mode.GIVER, "가격 변경 상품", "설명", UPDATED_PRICE, List.of())))
                .isInstanceOf(ProductNotEditableException.class);
        changePriceDirectly(f.productId, UPDATED_PRICE);

        // 3. 거래 철회 요청 및 승인
        requestTradeCancelService.execute(new RequestTradeCancelCommand(f.sellerId, f.productId, "철회 사유", List.of()));
        long cancelId = jdbc.queryForObject(
                "SELECT trade_cancel_id FROM tbl_trade_cancel WHERE status = 'PENDING' AND member_id = ?",
                Long.class, f.sellerId);
        approveTradeCancelService.execute(new ApproveTradeCancelCommand(cancelId, (buyerId, sellerId) -> {}));

        // 4. 0광산 완료 원장이 있으므로 상품 현재가(8,000)로 fallback 하지 않고 0광산으로 환불된다
        assertThat(gwangsanOf(f.buyerId)).isEqualTo(INITIAL_BALANCE);
        assertThat(gwangsanOf(f.sellerId)).isEqualTo(INITIAL_BALANCE);
        Integer buyerRefund = jdbc.queryForObject(
                "SELECT amount FROM tbl_gwangsan_ledger WHERE type = 'TRADE_CANCEL' AND ref_id = ? AND member_id = ?",
                Integer.class, cancelId, f.buyerId);
        Integer sellerRefund = jdbc.queryForObject(
                "SELECT amount FROM tbl_gwangsan_ledger WHERE type = 'TRADE_CANCEL' AND ref_id = ? AND member_id = ?",
                Integer.class, cancelId, f.sellerId);
        assertThat(buyerRefund).isZero();
        assertThat(sellerRefund).isZero();
    }

    private void changePriceDirectly(long productId, int price) {
        jdbc.update("UPDATE tbl_product SET gwangsan = ? WHERE product_id = ?", price, productId);
    }

    private int gwangsanOf(long memberId) {
        return jdbc.queryForObject("SELECT gwangsan FROM tbl_member_detail WHERE member_id = ?", Integer.class, memberId);
    }

    private Fixture fixture(int productPrice, long baseMessageId) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            String suffix = UUID.randomUUID().toString().substring(0, 8);
            HeadJpaEntity head = new HeadJpaEntity("본부" + suffix);
            em.persist(head);
            PlaceJpaEntity place = PlaceJpaEntity.builder().name("지점" + suffix).head(head).build();
            em.persist(place);
            DongJpaEntity dong = DongJpaEntity.builder().name("동" + suffix).build();
            em.persist(dong);

            MemberJpaEntity seller = MemberJpaEntity.builder().name("s" + suffix).nickname("s" + suffix)
                    .phoneNumber("s" + suffix).password("pw").role(MemberRole.ROLE_USER).status(MemberStatus.ACTIVE).build();
            MemberJpaEntity buyer = MemberJpaEntity.builder().name("b" + suffix).nickname("b" + suffix)
                    .phoneNumber("b" + suffix).password("pw").role(MemberRole.ROLE_USER).status(MemberStatus.ACTIVE).build();
            em.persist(seller);
            em.persist(buyer);
            em.persist(MemberDetailJpaEntity.builder().member(seller).dong(dong).place(place)
                    .gwangsan(INITIAL_BALANCE).light(0).description("").build());
            em.persist(MemberDetailJpaEntity.builder().member(buyer).dong(dong).place(place)
                    .gwangsan(INITIAL_BALANCE).light(0).description("").build());

            Product product = Product.builder().member(seller).title("상품" + suffix).description("설명")
                    .gwangsan(productPrice).type(Type.SERVICE).mode(Mode.GIVER).status(ProductStatus.ONGOING).build();
            em.persist(product);

            ChatRoomJpaEntity room = ChatRoomJpaEntity.builder().product(product).buyer(buyer).seller(seller)
                    .isActive(true).createdAt(LocalDateTime.now()).build();
            em.persist(room);
            em.persist(ChatMessageJpaEntity.builder().id(baseMessageId).room(room).sender(buyer)
                    .content("거래해요").messageType(MessageType.TEXT).checked(false).createdAt(LocalDateTime.now()).build());
            em.persist(ChatMessageJpaEntity.builder().id(baseMessageId + 1).room(room).sender(seller)
                    .content("좋아요").messageType(MessageType.TEXT).checked(false).createdAt(LocalDateTime.now()).build());
            em.flush();
            return new Fixture(seller.getId(), buyer.getId(), product.getId());
        });
    }

    private record Fixture(long sellerId, long buyerId, long productId) {}
}
