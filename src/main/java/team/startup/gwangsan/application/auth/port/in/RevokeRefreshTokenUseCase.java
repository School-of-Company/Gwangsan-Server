package team.startup.gwangsan.application.auth.port.in;

/** 회원 번호에 저장된 refresh token 을 삭제해 토큰 재발급을 막는다. */
public interface RevokeRefreshTokenUseCase {

    void execute(String phoneNumber);
}
