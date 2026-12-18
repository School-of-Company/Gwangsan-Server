package team.startup.gwangsan.application.member.port.out;

import team.startup.gwangsan.application.member.data.WithdrawalTarget;

import java.util.Optional;

/** 회원 업무 자신의 탈퇴 저장 능력. */
public interface MemberWithdrawalPort {

    /** 회원이 없으면 NotFoundMember, 상세가 없으면 NotFoundMemberDetail. */
    WithdrawalTarget loadTarget(Long memberId);

    /**
     * 회원 상세 행을 SELECT … FOR UPDATE 로 잠그고 잔액을 읽는다. 진행 중인 거래가 커밋할 때까지 기다린다.
     * 참조 재지정이 상품·거래 행을 잠근 뒤에 호출해야 거래(상품 → 회원 상세)와 잠금 순서가 같아진다.
     */
    int lockBalance(Long memberId);

    void saveWithdrawalRecord(String phoneNumber, Integer gwangsan, boolean banned);

    Optional<Long> findDummyMemberId();

    void reassignRecommender(Long memberId, Long dummyMemberId);

    void deleteDetail(Long memberId);

    void deleteMember(Long memberId);
}
