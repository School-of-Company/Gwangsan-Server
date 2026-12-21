package team.startup.gwangsan.adapter.security.auth;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import team.startup.gwangsan.application.member.data.MemberAccount;
import team.startup.gwangsan.domain.member.model.MemberRole;
import team.startup.gwangsan.domain.member.model.MemberStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("JwtFilter 단위 테스트")
class JwtFilterTest {

    @Mock private JwtProvider jwtProvider;
    @Mock private TokenParser tokenParser;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Nested
    @DisplayName("doFilter()는")
    class Describe_doFilter {

        @Test
        @DisplayName("it_활성 회원의 토큰이면 SecurityContext 에 인증을 저장한다")
        void it_authenticates_active_member() throws Exception {
            givenToken(MemberStatus.ACTIVE);

            new JwtFilter(jwtProvider, tokenParser).doFilter(request(), new MockHttpServletResponse(), new MockFilterChain());

            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        }

        @ParameterizedTest
        @EnumSource(value = MemberStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
        @DisplayName("it_활성 상태가 아닌 회원의 토큰이면 인증 없이 다음 필터로 전달한다")
        void it_does_not_authenticate_inactive_member(MemberStatus status) throws Exception {
            givenToken(status);
            MockHttpServletRequest request = request();
            MockFilterChain chain = new MockFilterChain();

            new JwtFilter(jwtProvider, tokenParser).doFilter(request, new MockHttpServletResponse(), chain);

            assertThat(chain.getRequest()).isSameAs(request);
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        }
    }

    private void givenToken(MemberStatus status) {
        MemberDetails details = new MemberDetails(
                new MemberAccount(1L, "회원", "010-0000-0000", "pw", MemberRole.ROLE_USER, status));
        when(tokenParser.resolveToken(org.mockito.ArgumentMatchers.any())).thenReturn("access-token");
        when(jwtProvider.validateAccessToken("access-token")).thenReturn(true);
        when(tokenParser.getAuthentication("access-token"))
                .thenReturn(new UsernamePasswordAuthenticationToken(details, "", details.getAuthorities()));
    }

    private static MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/posts");
        request.addHeader("Authorization", "Bearer access-token");
        return request;
    }
}
