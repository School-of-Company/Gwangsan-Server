package team.startup.gwangsan.adapter.security.auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("JwtProperties 단위 테스트")
class JwtPropertiesTest {

    private static final String VALID = "0123456789abcdef0123456789abcdef";

    @Nested
    @DisplayName("생성자는")
    class Describe_constructor {

        @Test
        @DisplayName("it_32바이트 이상의 비밀값이면 그대로 보관한다")
        void it_keeps_valid_secrets() {
            JwtProperties properties = new JwtProperties(VALID, VALID + "x");

            assertThat(properties.getAccessSecret()).isEqualTo(VALID);
            assertThat(properties.getRefreshSecret()).isEqualTo(VALID + "x");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {" ", "${JWT_ACCESS_SECRET}", "short-secret"})
        @DisplayName("it_access 비밀값이 없거나 치환되지 않았거나 32바이트 미만이면 기동을 막는다")
        void it_rejects_invalid_access_secret(String secret) {
            assertThatThrownBy(() -> new JwtProperties(secret, VALID)).isInstanceOf(IllegalStateException.class);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {" ", "${JWT_REFRESH_SECRET}", "short-secret"})
        @DisplayName("it_refresh 비밀값이 없거나 치환되지 않았거나 32바이트 미만이면 기동을 막는다")
        void it_rejects_invalid_refresh_secret(String secret) {
            assertThatThrownBy(() -> new JwtProperties(VALID, secret)).isInstanceOf(IllegalStateException.class);
        }
    }
}
