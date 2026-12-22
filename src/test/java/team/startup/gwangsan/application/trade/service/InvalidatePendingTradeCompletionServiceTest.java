package team.startup.gwangsan.application.trade.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import team.startup.gwangsan.application.trade.data.TradeStatusChange;
import team.startup.gwangsan.application.trade.port.out.TradeChatPort;
import team.startup.gwangsan.application.trade.port.out.TradeCompletePort;
import team.startup.gwangsan.application.trade.port.out.TradeStatusPort;
import team.startup.gwangsan.domain.trade.model.TradeComplete;
import team.startup.gwangsan.domain.trade.model.TradeStatus;

import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("InvalidatePendingTradeCompletionService 단위 테스트")
class InvalidatePendingTradeCompletionServiceTest {

    @Mock TradeCompletePort tradeCompletePort;
    @Mock TradeChatPort tradeChatPort;
    @Mock TradeStatusPort tradeStatusPort;
    @InjectMocks InvalidatePendingTradeCompletionService service;

    private static TradeComplete pending(long id, long buyerId) {
        return new TradeComplete(id, 7L, buyerId, 10L, TradeStatus.PENDING, false, null, null, 3000);
    }

    @Nested
    @DisplayName("execute 는")
    class Describe_execute {

        @Test
        @DisplayName("대기 요청을 모두 지우고 채팅방이 있는 요청마다 요청 없음 상태를 전달한다")
        void it_deletes_pending_and_publishes_reset() {
            when(tradeCompletePort.findAllPending(7L)).thenReturn(List.of(pending(1L, 20L), pending(2L, 30L)));
            when(tradeChatPort.findRoomId(7L, 20L, 10L)).thenReturn(Optional.of(500L));
            when(tradeChatPort.findRoomId(7L, 30L, 10L)).thenReturn(Optional.empty());

            service.execute(7L);

            verify(tradeCompletePort).delete(1L);
            verify(tradeCompletePort).delete(2L);
            verify(tradeStatusPort).publish(new TradeStatusChange(500L, 7L, false, false, null, null));
            verifyNoMoreInteractions(tradeStatusPort);
        }

        @Test
        @DisplayName("대기 요청이 없으면 아무것도 하지 않는다")
        void it_does_nothing_without_pending() {
            when(tradeCompletePort.findAllPending(7L)).thenReturn(List.of());

            service.execute(7L);

            verify(tradeCompletePort, never()).delete(anyLong());
            verifyNoInteractions(tradeChatPort, tradeStatusPort);
        }
    }
}
