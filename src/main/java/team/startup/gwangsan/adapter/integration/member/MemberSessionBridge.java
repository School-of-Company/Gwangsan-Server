package team.startup.gwangsan.adapter.integration.member;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import team.startup.gwangsan.application.auth.port.in.RevokeRefreshTokenUseCase;
import team.startup.gwangsan.application.member.port.out.MemberSessionPort;

/** member → auth 공개 use case 연결. 회원 비활성화 시 refresh token 을 삭제한다. */
@Component
@RequiredArgsConstructor
public class MemberSessionBridge implements MemberSessionPort {

    private final RevokeRefreshTokenUseCase revokeRefreshTokenUseCase;

    @Override
    public void revoke(String phoneNumber) {
        revokeRefreshTokenUseCase.execute(phoneNumber);
    }
}
