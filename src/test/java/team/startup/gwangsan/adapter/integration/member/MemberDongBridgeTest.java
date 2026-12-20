package team.startup.gwangsan.adapter.integration.member;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import team.startup.gwangsan.application.dong.data.DongResult;
import team.startup.gwangsan.application.dong.port.in.DongQuery;
import team.startup.gwangsan.domain.auth.exception.DongNotFoundException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("MemberDongBridge 단위 테스트")
class MemberDongBridgeTest {

    @Mock private DongQuery dongQuery;

    private MemberDongBridge bridge() {
        return new MemberDongBridge(dongQuery);
    }

    @Nested
    @DisplayName("requireIdByName() 는")
    class Describe_require_id_by_name {

        @Test
        @DisplayName("동이 존재하면 동 id 를 반환한다")
        void it_returns_dong_id_when_dong_exists() {
            when(dongQuery.findByName("수완동")).thenReturn(Optional.of(new DongResult(7, "수완동")));

            assertThat(bridge().requireIdByName("수완동")).isEqualTo(7);
        }

        @Test
        @DisplayName("동이 없으면 DongNotFoundException 을 던진다")
        void it_throws_dong_not_found_exception() {
            when(dongQuery.findByName("없는동")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> bridge().requireIdByName("없는동"))
                    .isInstanceOf(DongNotFoundException.class);
        }
    }
}
