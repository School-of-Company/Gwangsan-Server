package team.startup.gwangsan.application.member.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import team.startup.gwangsan.application.member.data.UpdateMyDongCommand;
import team.startup.gwangsan.application.member.port.out.LoadMemberPort;
import team.startup.gwangsan.application.member.port.out.ResolveDongPort;
import team.startup.gwangsan.application.member.port.out.SaveMemberPort;
import team.startup.gwangsan.domain.auth.exception.DongNotFoundException;
import team.startup.gwangsan.domain.common.ActorContext;
import team.startup.gwangsan.domain.member.exception.NotFoundMemberDetailException;
import team.startup.gwangsan.domain.member.model.MemberDetail;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("UpdateMyDongService 단위 테스트")
class UpdateMyDongServiceTest {

    private static final ActorContext ACTOR = new ActorContext(1L, ActorContext.Role.ROLE_USER);

    @Mock private LoadMemberPort loadMemberPort;
    @Mock private SaveMemberPort saveMemberPort;
    @Mock private ResolveDongPort resolveDongPort;

    private UpdateMyDongService service() {
        return new UpdateMyDongService(loadMemberPort, saveMemberPort, resolveDongPort);
    }

    @Nested
    @DisplayName("execute() 는")
    class Describe_execute {

        @ParameterizedTest
        @EnumSource(ActorContext.Role.class)
        @DisplayName("역할에 관계없이 동 이름을 확인한 뒤 회원 상세의 동만 바꾸고 지점은 유지한 채 저장한다")
        void it_changes_dong_independently_of_place_for_any_role(ActorContext.Role role) {
            MemberDetail detail = MemberDetail.applicant(3, 2, "설명");
            when(resolveDongPort.requireIdByName("수완동")).thenReturn(7);
            when(loadMemberPort.findDetail(1L)).thenReturn(Optional.of(detail));

            service().execute(new UpdateMyDongCommand(new ActorContext(1L, role), "수완동"));

            verify(resolveDongPort).requireIdByName("수완동");
            assertThat(detail.getDongId()).isEqualTo(7);
            assertThat(detail.getPlaceId()).isEqualTo(2);
            verify(saveMemberPort).saveDetail(detail);
        }

        @Test
        @DisplayName("존재하지 않는 동이면 회원 상세 조회·저장 없이 DongNotFoundException 을 던진다")
        void it_propagates_dong_not_found() {
            when(resolveDongPort.requireIdByName("없는동")).thenThrow(new DongNotFoundException());

            assertThatThrownBy(() -> service().execute(new UpdateMyDongCommand(ACTOR, "없는동")))
                    .isInstanceOf(DongNotFoundException.class);
            verifyNoInteractions(loadMemberPort, saveMemberPort);
        }

        @Test
        @DisplayName("회원 상세가 없으면 NotFoundMemberDetailException 을 던진다")
        void it_throws_not_found_member_detail_exception() {
            when(resolveDongPort.requireIdByName("수완동")).thenReturn(7);
            when(loadMemberPort.findDetail(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service().execute(new UpdateMyDongCommand(ACTOR, "수완동")))
                    .isInstanceOf(NotFoundMemberDetailException.class);
            verify(saveMemberPort, never()).saveDetail(any());
        }
    }
}
