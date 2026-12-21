package team.startup.gwangsan.infrastructure.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 운영 설정(application.yml)의 비밀값은 기본값 없이 환경변수로만 받아, 빠지면 기동이 실패해야 한다. */
@DisplayName("application.yml 비밀값 설정")
class ApplicationSecretConfigTest {

    @Nested
    @DisplayName("환경변수가 없으면")
    class Describe_without_environment {

        @ParameterizedTest
        @ValueSource(strings = {"jwt.accessSecret", "jwt.refreshSecret", "spring.datasource.password"})
        @DisplayName("it_비밀값을 기본값으로 채우지 않는다")
        void it_has_no_default_secret(String key) throws IOException {
            MockEnvironment environment = new MockEnvironment();
            new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                    .forEach(environment.getPropertySources()::addLast);

            assertThatThrownBy(() -> environment.getProperty(key)).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
