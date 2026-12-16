package team.startup.gwangsan.application.member.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.member.data.WithdrawMemberCommand;
import team.startup.gwangsan.application.member.data.WithdrawalTarget;
import team.startup.gwangsan.application.member.port.in.WithdrawMemberUseCase;
import team.startup.gwangsan.application.member.port.out.GwangsanBalancePort;
import team.startup.gwangsan.application.member.port.out.MemberReferenceCleanupPort;
import team.startup.gwangsan.application.member.port.out.MemberWithdrawalPort;
import team.startup.gwangsan.domain.member.exception.DummyMemberDeletionNotAllowedException;
import team.startup.gwangsan.domain.member.exception.NotFoundDummyMemberException;
import team.startup.gwangsan.domain.member.model.GwangsanLedgerType;

@Service
@RequiredArgsConstructor
public class WithdrawMemberService implements WithdrawMemberUseCase {

    private final MemberWithdrawalPort memberWithdrawalPort;
    private final MemberReferenceCleanupPort memberReferenceCleanupPort;
    private final GwangsanBalancePort gwangsanBalancePort;

    // 어느 단계든 실패하면 탈퇴 기록과 원장 기록까지 전부 rollback 된다.
    // 잔액은 참조 재지정(상품·거래 행 잠금) 뒤 회원 상세 삭제 직전에 잠가 읽는다. 거래와 잠금 순서를 맞춰 데드락을 피하고,
    // 탈퇴 중 커밋된 거래까지 반영한 잔액을 기록한다.
    @Override
    @Transactional
    public void execute(WithdrawMemberCommand command) {
        Long memberId = command.memberId();
        WithdrawalTarget target = memberWithdrawalPort.loadTarget(memberId);

        Long dummyId = memberWithdrawalPort.findDummyMemberId()
                .orElseThrow(NotFoundDummyMemberException::new);
        if (memberId.equals(dummyId)) {
            throw new DummyMemberDeletionNotAllowedException();
        }

        memberWithdrawalPort.reassignRecommender(memberId, dummyId);
        memberReferenceCleanupPort.reassignReferences(memberId, dummyId);
        memberReferenceCleanupPort.deletePersonalData(memberId);
        int gwangsan = memberWithdrawalPort.lockBalance(memberId);
        memberWithdrawalPort.saveWithdrawalRecord(target.phoneNumber(), gwangsan, command.banned());
        gwangsanBalancePort.record(memberId, -gwangsan, 0, GwangsanLedgerType.WITHDRAWAL, memberId);
        memberWithdrawalPort.deleteDetail(memberId);
        memberWithdrawalPort.deleteMember(memberId);
    }
}
