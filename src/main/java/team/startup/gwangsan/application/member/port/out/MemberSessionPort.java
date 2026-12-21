package team.startup.gwangsan.application.member.port.out;

/** 회원 상태가 활성이 아니게 될 때 기존 로그인 세션(refresh token)을 끊는다. */
public interface MemberSessionPort {

    void revoke(String phoneNumber);
}
