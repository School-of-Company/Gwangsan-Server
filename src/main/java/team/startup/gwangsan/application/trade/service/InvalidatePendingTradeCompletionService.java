package team.startup.gwangsan.application.trade.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.trade.data.TradeStatusChange;
import team.startup.gwangsan.application.trade.port.in.InvalidatePendingTradeCompletionUseCase;
import team.startup.gwangsan.application.trade.port.out.TradeChatPort;
import team.startup.gwangsan.application.trade.port.out.TradeCompletePort;
import team.startup.gwangsan.application.trade.port.out.TradeStatusPort;
import team.startup.gwangsan.domain.trade.model.TradeComplete;

/** 호출자(게시글 수정)가 상품 잠금을 잡은 트랜잭션 안에서 실행한다. */
@Service
@RequiredArgsConstructor
public class InvalidatePendingTradeCompletionService implements InvalidatePendingTradeCompletionUseCase {

    private final TradeCompletePort tradeCompletePort;
    private final TradeChatPort tradeChatPort;
    private final TradeStatusPort tradeStatusPort;

    @Override
    @Transactional
    public void execute(long productId) {
        for (TradeComplete pending : tradeCompletePort.findAllPending(productId)) {
            tradeCompletePort.delete(pending.id());
            // 대기 요청이 사라지면 요청 버튼이 다시 열린다(완료·요청 상태 모두 없음).
            tradeChatPort.findRoomId(productId, pending.buyerId(), pending.sellerId())
                    .ifPresent(roomId -> tradeStatusPort.publish(
                            new TradeStatusChange(roomId, productId, false, false, null, null)));
        }
    }
}
