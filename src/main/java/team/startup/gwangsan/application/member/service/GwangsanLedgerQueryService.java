package team.startup.gwangsan.application.member.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.member.port.in.GwangsanLedgerQuery;
import team.startup.gwangsan.application.member.port.out.GwangsanBalancePort;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class GwangsanLedgerQueryService implements GwangsanLedgerQuery {

    private final GwangsanBalancePort gwangsanBalancePort;

    @Override
    @Transactional(readOnly = true)
    public Optional<Integer> findCompletedTradeAmount(long tradeCompleteId, long sellerId) {
        return gwangsanBalancePort.findCompletedTradeAmount(tradeCompleteId, sellerId);
    }
}
