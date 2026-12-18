package team.startup.gwangsan.application.member.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.member.data.ReconcileResult;
import team.startup.gwangsan.application.member.port.in.ReconcileGwangsanUseCase;
import team.startup.gwangsan.application.member.port.out.GwangsanBalancePort;

@Service
@RequiredArgsConstructor
public class ReconcileGwangsanService implements ReconcileGwangsanUseCase {

    private final GwangsanBalancePort gwangsanBalancePort;

    @Override
    @Transactional(readOnly = true)
    public ReconcileResult execute() {
        return gwangsanBalancePort.reconcile();
    }
}
