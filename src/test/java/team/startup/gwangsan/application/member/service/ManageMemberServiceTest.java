package team.startup.gwangsan.application.member.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import team.startup.gwangsan.application.member.port.out.LoadMemberPort;
import team.startup.gwangsan.application.member.port.out.MemberSessionPort;
import team.startup.gwangsan.application.member.port.out.SaveMemberPort;
import team.startup.gwangsan.domain.member.model.Member;
import team.startup.gwangsan.domain.member.model.MemberRole;
import team.startup.gwangsan.domain.member.model.MemberStatus;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("ManageMemberService 단위 테스트")
class ManageMemberServiceTest {

    private static final String PHONE_NUMBER = "010-1234-5678";

    @Mock private LoadMemberPort loadMemberPort;
    @Mock private SaveMemberPort saveMemberPort;
    @Mock private MemberSessionPort memberSessionPort;
    @InjectMocks private ManageMemberService service;

    private Member member(MemberStatus status) {
        return new Member(1L, "회원", "닉네임", "pw", PHONE_NUMBER, null, MemberRole.ROLE_USER, status, null);
    }

    @Nested
    @DisplayName("changeStatus() 메서드는")
    class Describe_changeStatus {

        @ParameterizedTest
        @EnumSource(value = MemberStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("it_활성 상태가 아닌 상태로 바꾸면 저장 후 회원의 refresh token 을 삭제한다")
        void it_revokes_refresh_token_when_member_becomes_inactive(MemberStatus status) {
            Member member = member(MemberStatus.ACTIVE);
            when(loadMemberPort.findById(1L)).thenReturn(Optional.of(member));

            service.changeStatus(1L, status);

            assertThat(member.getStatus()).isEqualTo(status);
            verify(saveMemberPort).save(member);
            verify(memberSessionPort).revoke(PHONE_NUMBER);
        }

        @Test
        @DisplayName("it_활성 상태로 바꾸면 refresh token 을 삭제하지 않는다")
        void it_keeps_refresh_token_when_member_becomes_active() {
            Member member = member(MemberStatus.SUSPENDED);
            when(loadMemberPort.findById(1L)).thenReturn(Optional.of(member));

            service.changeStatus(1L, MemberStatus.ACTIVE);

            verify(saveMemberPort).save(member);
            verifyNoInteractions(memberSessionPort);
        }
    }
}
