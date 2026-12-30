package team.startup.gwangsan.domain.trade.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import team.startup.gwangsan.domain.trade.exception.*;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("거래 순수 규칙 단위 테스트")
class TradeRulesTest {

    private static final long OWNER = 1L;
    private static final long OTHER = 2L;

    @Nested
    @DisplayName("TradeProduct.sides() 는")
    class Describe_sides {

        @Test
        @DisplayName("GIVER 글이면 작성자가 판매자, 상대가 구매자다")
        void it_makes_owner_seller_for_giver() {
            TradeProduct product = new TradeProduct(10L, OWNER, true, ProductPhase.ONGOING, 100);

            assertThat(product.sides(OWNER, OTHER)).isEqualTo(new TradeSides(OTHER, OWNER, false));
            assertThat(product.sides(OTHER, OWNER)).isEqualTo(new TradeSides(OTHER, OWNER, true));
        }

        @Test
        @DisplayName("RECEIVER 글이면 작성자가 구매자다")
        void it_makes_owner_buyer_for_receiver() {
            TradeProduct product = new TradeProduct(10L, OWNER, false, ProductPhase.ONGOING, 100);

            assertThat(product.sides(OWNER, OTHER)).isEqualTo(new TradeSides(OWNER, OTHER, true));
        }

        @Test
        @DisplayName("완료된 상품이면 TradeAlreadyCompleteException 을 던진다")
        void it_rejects_completed_product() {
            TradeProduct product = new TradeProduct(10L, OWNER, true, ProductPhase.COMPLETED, 100);

            assertThatThrownBy(product::validateNotCompleted).isInstanceOf(TradeAlreadyCompleteException.class);
        }
    }

    @Nested
    @DisplayName("TradeComplete 는")
    class Describe_trade_complete {

        @Test
        @DisplayName("요청한 쪽 역할을 requestedBySeller 로 남긴다")
        void it_records_requester_role() {
            TradeComplete bySeller = TradeComplete.request(10L, new TradeSides(OTHER, OWNER, false), 100);

            assertThat(bySeller.status()).isEqualTo(TradeStatus.PENDING);
            assertThat(bySeller.requestedBySeller()).isTrue();
            assertThat(bySeller.buyerId()).isEqualTo(OTHER);
            assertThat(bySeller.sellerId()).isEqualTo(OWNER);
        }

        @Test
        @DisplayName("상대방이 확정하면 COMPLETED 와 완료 시각을 갖는다")
        void it_confirms_by_counterpart() {
            TradeComplete pending = TradeComplete.request(10L, new TradeSides(OTHER, OWNER, false), 100);
            LocalDateTime now = LocalDateTime.of(2026, 3, 1, 12, 0);

            pending.confirm(true, now);

            assertThat(pending.status()).isEqualTo(TradeStatus.COMPLETED);
            assertThat(pending.completedAt()).isEqualTo(now);
        }

        @Test
        @DisplayName("본인이 만든 요청을 확정하면 TradeAlreadyCompleteRequestException 을 던지고 상태를 바꾸지 않는다")
        void it_rejects_self_confirm() {
            TradeComplete pending = TradeComplete.request(10L, new TradeSides(OTHER, OWNER, false), 100);

            assertThatThrownBy(() -> pending.confirm(false, LocalDateTime.now()))
                    .isInstanceOf(TradeAlreadyCompleteRequestException.class);
            assertThat(pending.status()).isEqualTo(TradeStatus.PENDING);
        }

        @Test
        @DisplayName("옮길 광산은 동의 광산과 같을 때 현재 가격이고, 다르면 TradeTermsChangedException 이다. 이전 요청(null)은 현재 가격이다")
        void it_checks_agreed_gwangsan() {
            TradeComplete agreed = TradeComplete.request(10L, new TradeSides(OTHER, OWNER, false), 100);
            TradeComplete legacy = new TradeComplete(1L, 10L, OTHER, OWNER, TradeStatus.PENDING, false, null, null);

            assertThat(agreed.amountToTransfer(100)).isEqualTo(100);
            assertThatThrownBy(() -> agreed.amountToTransfer(200)).isInstanceOf(TradeTermsChangedException.class);
            assertThat(legacy.amountToTransfer(200)).isEqualTo(200);
        }

        @Test
        @DisplayName("요청자가 아닌 쪽의 요청 취소는 NotTradeCompleteRequesterException 이다")
        void it_rejects_withdraw_by_counterpart() {
            TradeComplete pending = TradeComplete.request(10L, new TradeSides(OTHER, OWNER, true), 100);

            pending.validateWithdrawableBy(true);
            assertThatThrownBy(() -> pending.validateWithdrawableBy(false))
                    .isInstanceOf(NotTradeCompleteRequesterException.class);
        }
    }

    @Nested
    @DisplayName("TradeCancel 은")
    class Describe_trade_cancel {

        @Test
        @DisplayName("PENDING 이 아니면 승인할 수 없다")
        void it_approves_only_pending() {
            TradeCancel cancel = new TradeCancel(1L, 10L, OWNER, "사유", TradeCancelStatus.APPROVED);

            assertThatThrownBy(cancel::approve).isInstanceOf(CannotPendingTradeCancelException.class);
        }

        @Test
        @DisplayName("본인이 낸 요청에 다시 요청하면 AlreadyTradeCancelRequestException 이다")
        void it_rejects_repeated_request() {
            TradeCancel cancel = TradeCancel.request(10L, OWNER, "사유");

            assertThatThrownBy(() -> cancel.validateAgreementBy(OWNER)).isInstanceOf(AlreadyTradeCancelRequestException.class);
            cancel.validateAgreementBy(OTHER);
        }

        @Test
        @DisplayName("관리자 기각은 PENDING 만 REJECTED 로 바꾸고 나머지는 CannotPendingTradeCancelException 이다")
        void it_rejects_only_pending() {
            TradeCancel pending = TradeCancel.request(10L, OWNER, "사유");
            pending.reject();
            assertThat(pending.status()).isEqualTo(TradeCancelStatus.REJECTED);

            for (TradeCancelStatus done : List.of(TradeCancelStatus.APPROVED, TradeCancelStatus.REJECTED, TradeCancelStatus.WITHDRAWN)) {
                TradeCancel cancel = new TradeCancel(1L, 10L, OWNER, "사유", done);
                assertThatThrownBy(cancel::reject).isInstanceOf(CannotPendingTradeCancelException.class);
                assertThat(cancel.status()).isEqualTo(done);
            }
        }

        @Test
        @DisplayName("요청자만 철회 요청을 취소할 수 있다")
        void it_withdraws_by_requester_only() {
            TradeCancel cancel = TradeCancel.request(10L, OWNER, "사유");

            assertThatThrownBy(() -> cancel.withdraw(OTHER)).isInstanceOf(NotTradeCancelRequesterException.class);
            cancel.withdraw(OWNER);
            assertThat(cancel.status()).isEqualTo(TradeCancelStatus.WITHDRAWN);
        }
    }
}
