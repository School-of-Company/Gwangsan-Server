package team.startup.gwangsan.application.auth.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import team.startup.gwangsan.application.auth.port.in.RevokeRefreshTokenUseCase;
import team.startup.gwangsan.application.auth.port.out.RefreshTokenPort;

// 로그아웃과 같이 트랜잭션 없이 Redis 만 변경한다.
@Service
@RequiredArgsConstructor
public class RevokeRefreshTokenService implements RevokeRefreshTokenUseCase {

    private final RefreshTokenPort refreshTokenPort;

    @Override
    public void execute(String phoneNumber) {
        refreshTokenPort.deleteByPhoneNumber(phoneNumber);
    }
}
