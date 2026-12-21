package team.startup.gwangsan.application.auth.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import team.startup.gwangsan.application.auth.port.out.RefreshTokenPort;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("RevokeRefreshTokenService 단위 테스트")
class RevokeRefreshTokenServiceTest {

    @Mock private RefreshTokenPort refreshTokenPort;
    @InjectMocks private RevokeRefreshTokenService service;

    @Nested
    @DisplayName("execute() 메서드는")
    class Describe_execute {

        @Test
        @DisplayName("it_회원 번호의 refresh token 을 삭제한다")
        void it_deletes_refresh_token_of_phone_number() {
            service.execute("010-1234-5678");

            verify(refreshTokenPort).deleteByPhoneNumber("010-1234-5678");
        }
    }
}
