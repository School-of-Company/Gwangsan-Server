package team.startup.gwangsan.adapter.persistence.post;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import team.startup.gwangsan.adapter.persistence.member.MemberJpaEntity;
import team.startup.gwangsan.domain.member.model.MemberRole;
import team.startup.gwangsan.domain.member.model.MemberStatus;
import team.startup.gwangsan.domain.post.model.Mode;
import team.startup.gwangsan.domain.post.model.ProductStatus;
import team.startup.gwangsan.domain.post.model.ReservationStatus;
import team.startup.gwangsan.domain.post.model.Type;
import team.startup.gwangsan.infrastructure.config.QueryDslConfig;

import java.util.List;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

@DataJpaTest
@Import(QueryDslConfig.class)
@DisplayName("ProductReservationRepository 통합 테스트")
class ProductReservationRepositoryTest {

    @Autowired
    private TestEntityManager em;

    @Autowired
    private ProductReservationRepository productReservationRepository;

    private MemberJpaEntity createMember(String nickname, String phone) {
        return em.persist(MemberJpaEntity.builder()
                .name("테스트")
                .nickname(nickname)
                .password("pw")
                .phoneNumber(phone)
                .role(MemberRole.ROLE_USER)
                .status(MemberStatus.ACTIVE)
                .build());
    }

    private Product createProduct(MemberJpaEntity owner) {
        return em.persist(Product.builder()
                .title("상품")
                .description("설명")
                .gwangsan(5000)
                .member(owner)
                .type(Type.SERVICE)
                .mode(Mode.GIVER)
                .status(ProductStatus.ONGOING)
                .build());
    }

    private ProductReservation reserveAndCancel(Product product, MemberJpaEntity reserver) {
        ProductReservation reservation = productReservationRepository.save(ProductReservation.builder()
                .product(product)
                .reserver(reserver)
                .status(ReservationStatus.PENDING)
                .build());
        reservation.cancel();
        em.flush();
        return reservation;
    }

    @Test
    void dueReminderStateSurvivesReloadAndCancelledReservationsAreExcluded() {
        MemberJpaEntity seller = createMember("reminder-seller", "010-2001-0001");
        MemberJpaEntity buyer = createMember("reminder-buyer", "010-2001-0002");
        Product product = createProduct(seller);
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
        ProductReservation reservation = productReservationRepository.save(ProductReservation.builder()
                .product(product).reserver(buyer).status(ReservationStatus.PENDING)
                .scheduledAt(now.plusMinutes(15)).build());
        em.flush();
        em.clear();

        assertThat(productReservationRepository.findDueReminderIds(now, now.plusMinutes(30)))
                .contains(reservation.getId());
        ProductReservation reloaded = productReservationRepository.findByIdForUpdate(reservation.getId()).orElseThrow();
        reloaded.markReminder30Sent(now);
        em.flush();
        em.clear();
        assertThat(productReservationRepository.findDueReminderIds(now, now.plusMinutes(30)))
                .doesNotContain(reservation.getId());

        productReservationRepository.findByIdForUpdate(reservation.getId()).orElseThrow().cancel();
        em.flush();
        em.clear();
        assertThat(productReservationRepository.findDueReminderIds(now.plusMinutes(16), now.plusMinutes(46)))
                .doesNotContain(reservation.getId());
    }

    @Test
    void reservationWithoutScheduleIsSavedAndNeverDueForReminder() {
        MemberJpaEntity seller = createMember("unscheduled-seller", "010-2002-0001");
        MemberJpaEntity buyer = createMember("unscheduled-buyer", "010-2002-0002");
        Product product = createProduct(seller);
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
        ProductReservation reservation = productReservationRepository.save(ProductReservation.builder()
                .product(product).reserver(buyer).status(ReservationStatus.PENDING)
                .placeName("광산구청").address("광주 광산구").latitude(35.1).longitude(126.7).build());
        em.flush();
        em.clear();

        assertThat(productReservationRepository.findById(reservation.getId()).orElseThrow().getScheduledAt())
                .isNull();
        assertThat(productReservationRepository.findDueReminderIds(now.plusYears(1), now.plusYears(1)))
                .doesNotContain(reservation.getId());
    }

    @Nested
    @DisplayName("같은 상품의 예약을 반복 취소할 때")
    class Describe_repeated_cancel {

        @Test
        @DisplayName("취소 이력이 여러 건 쌓여도 저장에 실패하지 않는다")
        void it_saves_multiple_cancelled_reservations_for_same_product() {
            MemberJpaEntity seller = createMember("seller", "010-0001-0001");
            MemberJpaEntity reserver = createMember("reserver", "010-0001-0002");
            Product product = createProduct(seller);

            reserveAndCancel(product, reserver);

            assertThatCode(() -> reserveAndCancel(product, reserver)).doesNotThrowAnyException();

            em.clear();
            List<ProductReservation> reservations = productReservationRepository.findAll();
            assertThat(reservations)
                    .hasSize(2)
                    .allMatch(reservation -> reservation.getStatus() == ReservationStatus.CANCELLED);
        }
    }
}
