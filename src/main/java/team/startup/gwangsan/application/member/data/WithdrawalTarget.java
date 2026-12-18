package team.startup.gwangsan.application.member.data;

/** 잔액은 담지 않는다. 동시 거래와 엇갈리지 않도록 삭제 직전에 MemberWithdrawalPort.lockBalance 로 읽는다. */
public record WithdrawalTarget(String phoneNumber) {
}
