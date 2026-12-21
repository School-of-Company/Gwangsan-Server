package team.startup.gwangsan.adapter.security.auth;

import lombok.Getter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;

/**
 * JWT 서명 비밀값. application.yml 은 기본값 없이 환경변수로만 받는다.
 * 설정 binding 은 치환되지 않은 ${...} 를 문자열 그대로 넘기므로, 여기서 검사해 비밀값 없이 기동하지 않게 한다.
 */
@Getter
@ConfigurationProperties("jwt")
public class JwtProperties {

    // HS256 키 최소 길이(jjwt Keys.hmacShaKeyFor 가 요구하는 256bit).
    private static final int MIN_SECRET_BYTES = 32;

    private final String accessSecret;
    private final String refreshSecret;

    public JwtProperties(String accessSecret, String refreshSecret) {
        this.accessSecret = requireSecret("jwt.accessSecret(JWT_ACCESS_SECRET)", accessSecret);
        this.refreshSecret = requireSecret("jwt.refreshSecret(JWT_REFRESH_SECRET)", refreshSecret);
    }

    private static String requireSecret(String name, String value) {
        if (value == null || value.isBlank() || value.contains("${")) {
            throw new IllegalStateException(name + " 가 설정되지 않았습니다.");
        }
        if (value.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(name + " 는 " + MIN_SECRET_BYTES + "바이트 이상이어야 합니다.");
        }
        return value;
    }
}
