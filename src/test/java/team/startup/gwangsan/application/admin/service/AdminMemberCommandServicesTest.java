package team.startup.gwangsan.application.admin.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import team.startup.gwangsan.application.admin.data.AdjustGwangsanCommand;
import team.startup.gwangsan.application.admin.data.UpdateMemberLocationCommand;
import team.startup.gwangsan.application.admin.data.UpdateMemberRoleCommand;
import team.startup.gwangsan.application.admin.data.UpdateMemberStatusCommand;
import team.startup.gwangsan.application.admin.port.out.AdminMemberPort;
import team.startup.gwangsan.application.admin.port.out.AdminPlacePort;
import team.startup.gwangsan.domain.admin.exception.AdminPlaceMismatchException;
import team.startup.gwangsan.domain.admin.exception.HeadAdminRoleAssignmentForbiddenException;
import team.startup.gwangsan.domain.admin.exception.HeadAdminRoleChangeForbiddenException;
import team.startup.gwangsan.domain.admin.exception.PlaceAdminLimitExceededException;
import team.startup.gwangsan.domain.admin.exception.PlaceIdRequiredForPlaceAdminException;
import team.startup.gwangsan.domain.admin.exception.RoleChangeForbiddenException;
import team.startup.gwangsan.domain.admin.exception.InvalidGwangsanAdjustmentException;
import team.startup.gwangsan.domain.admin.exception.InvalidMemberLocationUpdateException;
import team.startup.gwangsan.domain.admin.model.AccountStatus;
import team.startup.gwangsan.domain.auth.exception.DongNotFoundException;
import team.startup.gwangsan.domain.auth.exception.PlaceNotFoundException;
import team.startup.gwangsan.domain.common.ActorContext;
import team.startup.gwangsan.domain.member.exception.NotFoundMemberException;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static team.startup.gwangsan.application.admin.service.AdminServiceFixture.*;

@DisplayName("관리자 회원 변경 유스케이스 (광산 조정·역할·상태)")
class AdminMemberCommandServicesTest {
    private final AdminMemberPort members = mock(AdminMemberPort.class);
    private final AdminPlacePort places = mock(AdminPlacePort.class);
    private final AdminScopeResolver resolver = new AdminScopeResolver(members, places);

    @Nested
    @DisplayName("AdjustGwangsanService 는")
    class Describe_adjust {
        private final AdjustGwangsanService service = new AdjustGwangsanService(resolver, members);

        @Test
        @DisplayName("it_같은 지점 회원의 광산을 음수 포함 그대로 조정한다")
        void it_adjusts_member_gwangsan() {
            givenAdmins(members, places);
            when(members.loadAdjustTargetPlaceId(5L)).thenReturn(OWN_PLACE);

            service.execute(new AdjustGwangsanCommand(PLACE_ADMIN, 5L, -3000));

            verify(members).adjustGwangsan(5L, -3000);
        }

        @Test
        @DisplayName("it_다른 지점 회원이면 조정하지 않는다")
        void it_rejects_other_place() {
            givenAdmins(members, places);
            when(members.loadAdjustTargetPlaceId(5L)).thenReturn(OTHER_PLACE);

            assertThatThrownBy(() -> service.execute(new AdjustGwangsanCommand(PLACE_ADMIN, 5L, 100)))
                    .isInstanceOf(AdminPlaceMismatchException.class);
            verify(members, never()).adjustGwangsan(anyLong(), any());
        }

        @Test
        @DisplayName("it_대상 회원 조회 실패는 회원 업무 예외를 그대로 전달한다")
        void it_propagates_not_found_member() {
            givenAdmins(members, places);
            when(members.loadAdjustTargetPlaceId(5L)).thenThrow(new NotFoundMemberException());

            assertThatThrownBy(() -> service.execute(new AdjustGwangsanCommand(PLACE_ADMIN, 5L, 100)))
                    .isInstanceOf(NotFoundMemberException.class);
        }

        @Test
        @DisplayName("it_조정 금액이 0이거나 없으면 InvalidGwangsanAdjustmentException 을 던진다")
        void it_rejects_zero_or_null_amount() {
            assertThatThrownBy(() -> service.execute(new AdjustGwangsanCommand(PLACE_ADMIN, 5L, 0)))
                    .isInstanceOf(InvalidGwangsanAdjustmentException.class);
            assertThatThrownBy(() -> service.execute(new AdjustGwangsanCommand(PLACE_ADMIN, 5L, null)))
                    .isInstanceOf(InvalidGwangsanAdjustmentException.class);
            verifyNoInteractions(members, places);
        }
    }

    @Nested
    @DisplayName("UpdateMemberRoleService 는")
    class Describe_role {
        private final UpdateMemberRoleService service = new UpdateMemberRoleService(resolver, members);

        @Test
        @DisplayName("it_회원 존재와 지점을 확인한 뒤 역할과 지점을 변경한다")
        void it_updates_role_and_place() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, 2);

            service.execute(new UpdateMemberRoleCommand(HEAD_ADMIN, 5L, ActorContext.Role.ROLE_PLACE_ADMIN, 2));

            var order = inOrder(members);
            order.verify(members).requireMember(5L);
            order.verify(members).loadPlace(5L);
            order.verify(members).changeRole(5L, ActorContext.Role.ROLE_PLACE_ADMIN, 2);
        }

        @Test
        @DisplayName("it_대상 회원이 없으면 변경하지 않는다")
        void it_stops_when_member_missing() {
            givenAdmins(members, places);
            doThrow(new NotFoundMemberException()).when(members).requireMember(5L);

            assertThatThrownBy(() -> service.execute(new UpdateMemberRoleCommand(HEAD_ADMIN, 5L, ActorContext.Role.ROLE_USER, null)))
                    .isInstanceOf(NotFoundMemberException.class);
            verify(members, never()).changeRole(anyLong(), any(), any());
        }

        @Test
        @DisplayName("it_코디네이터가 역할을 변경하려 하면 403 예외를 던진다")
        void it_rejects_role_change_by_place_admin() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);

            assertThatThrownBy(() -> service.execute(new UpdateMemberRoleCommand(PLACE_ADMIN, 5L, ActorContext.Role.ROLE_HEAD_ADMIN, OWN_PLACE)))
                    .isInstanceOf(RoleChangeForbiddenException.class);
            verifyNoInteractions(members);
        }

        @Test
        @DisplayName("it_사무국이 다른 회원을 사무국으로 지정하려 하면 403 예외를 던진다")
        void it_rejects_assigning_head_admin_role() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);

            assertThatThrownBy(() -> service.execute(new UpdateMemberRoleCommand(HEAD_ADMIN, 5L, ActorContext.Role.ROLE_HEAD_ADMIN, OWN_PLACE)))
                    .isInstanceOf(HeadAdminRoleAssignmentForbiddenException.class);
            verifyNoInteractions(members);
        }

        @Test
        @DisplayName("it_대상 회원이 이미 사무국이면 강등하지 않고 403 예외를 던진다")
        void it_rejects_changing_head_admin_role() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);
            when(members.isHeadAdmin(5L)).thenReturn(true);

            assertThatThrownBy(() -> service.execute(new UpdateMemberRoleCommand(HEAD_ADMIN, 5L, ActorContext.Role.ROLE_USER, null)))
                    .isInstanceOf(HeadAdminRoleChangeForbiddenException.class);
            verify(members, never()).changeRole(anyLong(), any(), any());
        }

        @Test
        @DisplayName("it_사무국이 자기 자신을 강등하려 하면 403 예외를 던진다")
        void it_rejects_self_demotion() {
            givenAdmins(members, places);
            when(members.isHeadAdmin(HEAD_ADMIN.memberId())).thenReturn(true);

            assertThatThrownBy(() -> service.execute(new UpdateMemberRoleCommand(HEAD_ADMIN, HEAD_ADMIN.memberId(), ActorContext.Role.ROLE_PLACE_ADMIN, OWN_PLACE)))
                    .isInstanceOf(HeadAdminRoleChangeForbiddenException.class);
            verify(members, never()).changeRole(anyLong(), any(), any());
        }

        @Test
        @DisplayName("it_코디네이터로 지정할 때 placeId 가 없으면 400 예외를 던진다")
        void it_rejects_place_admin_without_place_id() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);

            assertThatThrownBy(() -> service.execute(new UpdateMemberRoleCommand(HEAD_ADMIN, 5L, ActorContext.Role.ROLE_PLACE_ADMIN, null)))
                    .isInstanceOf(PlaceIdRequiredForPlaceAdminException.class);
            verifyNoInteractions(members);
        }

        @Test
        @DisplayName("it_사무국이 본부 밖 지점으로 지정하려 하면 403 예외를 던진다")
        void it_rejects_new_place_outside_head_scope() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);

            assertThatThrownBy(() -> service.execute(new UpdateMemberRoleCommand(HEAD_ADMIN, 5L, ActorContext.Role.ROLE_PLACE_ADMIN, OTHER_PLACE)))
                    .isInstanceOf(AdminPlaceMismatchException.class);
            verify(members, never()).changeRole(anyLong(), any(), any());
        }

        @Test
        @DisplayName("it_지점에 코디네이터가 이미 2명이면 추가 지정 시 409 예외를 던진다")
        void it_rejects_when_place_admin_limit_exceeded() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, 2);
            when(members.countPlaceAdminsExcludingMember(2, 5L)).thenReturn(2L);

            assertThatThrownBy(() -> service.execute(new UpdateMemberRoleCommand(HEAD_ADMIN, 5L, ActorContext.Role.ROLE_PLACE_ADMIN, 2)))
                    .isInstanceOf(PlaceAdminLimitExceededException.class);
            verify(members, never()).changeRole(anyLong(), any(), any());
        }

        @Test
        @DisplayName("it_지점에 코디네이터가 1명이면 두 번째 코디네이터 지정을 허용한다")
        void it_allows_second_place_admin_in_same_place() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, 2);
            when(members.countPlaceAdminsExcludingMember(2, 5L)).thenReturn(1L);

            service.execute(new UpdateMemberRoleCommand(HEAD_ADMIN, 5L, ActorContext.Role.ROLE_PLACE_ADMIN, 2));

            verify(members).changeRole(5L, ActorContext.Role.ROLE_PLACE_ADMIN, 2);
        }

        @Test
        @DisplayName("it_본부 밖 지점 회원이면 변경하지 않는다")
        void it_rejects_other_place() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OTHER_PLACE);

            assertThatThrownBy(() -> service.execute(new UpdateMemberRoleCommand(HEAD_ADMIN, 5L, ActorContext.Role.ROLE_USER, null)))
                    .isInstanceOf(AdminPlaceMismatchException.class);
            verify(members, never()).changeRole(anyLong(), any(), any());
        }
    }

    @Nested
    @DisplayName("UpdateMemberStatusService 는")
    class Describe_status {
        private final UpdateMemberStatusService service = new UpdateMemberStatusService(resolver, members);

        @Test
        @DisplayName("it_WITHDRAWN 이 아니면 상태만 바꾼다")
        void it_updates_member_status() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);

            service.execute(new UpdateMemberStatusCommand(PLACE_ADMIN, 5L, AccountStatus.SUSPENDED));

            verify(members).changeStatus(5L, AccountStatus.SUSPENDED);
            verify(members, never()).withdrawBanned(anyLong());
        }

        @Test
        @DisplayName("it_WITHDRAWN 이면 재가입 차단 탈퇴를 수행하고 상태 변경은 하지 않는다")
        void it_withdraws_banned_member() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);

            service.execute(new UpdateMemberStatusCommand(PLACE_ADMIN, 5L, AccountStatus.WITHDRAWN));

            verify(members).withdrawBanned(5L);
            verify(members, never()).changeStatus(anyLong(), any());
        }

        @Test
        @DisplayName("it_다른 지점 회원은 탈퇴시키지 않는다")
        void it_rejects_other_place() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OTHER_PLACE);

            assertThatThrownBy(() -> service.execute(new UpdateMemberStatusCommand(PLACE_ADMIN, 5L, AccountStatus.WITHDRAWN)))
                    .isInstanceOf(AdminPlaceMismatchException.class);
            verify(members, never()).withdrawBanned(anyLong());
        }
    }

    @Nested
    @DisplayName("UpdateMemberLocationService 는")
    class Describe_location {
        private final UpdateMemberLocationService service = new UpdateMemberLocationService(resolver, members, places);

        @Test
        @DisplayName("it_동만 전달되면 동만 수정한다")
        void it_updates_dong_only() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);
            when(places.requireDongIdByName("수완동")).thenReturn(11);

            service.execute(new UpdateMemberLocationCommand(PLACE_ADMIN, 5L, "수완동", null));

            verify(members).changeLocation(5L, 11, null);
            verify(places, never()).requirePlace(any());
        }

        @Test
        @DisplayName("it_지점만 전달되면 범위 내 새 지점만 수정한다")
        void it_updates_place_only() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);
            when(places.requirePlace(2)).thenReturn(2);

            service.execute(new UpdateMemberLocationCommand(HEAD_ADMIN, 5L, null, 2));

            verify(places).requirePlace(2);
            verify(places, never()).requireDongIdByName(any());
            verify(members).changeLocation(5L, null, 2);
        }

        @Test
        @DisplayName("it_동과 지점이 모두 전달되면 둘 다 수정한다")
        void it_updates_both_dong_and_place() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);
            when(places.requirePlace(2)).thenReturn(2);
            when(places.requireDongIdByName("수완동")).thenReturn(11);

            service.execute(new UpdateMemberLocationCommand(HEAD_ADMIN, 5L, "수완동", 2));

            verify(members).changeLocation(5L, 11, 2);
        }

        @Test
        @DisplayName("it_동과 지점이 모두 없으면 InvalidMemberLocationUpdateException 을 던진다")
        void it_throws_when_both_dong_and_place_missing() {
            assertThatThrownBy(() -> service.execute(new UpdateMemberLocationCommand(HEAD_ADMIN, 5L, null, null)))
                    .isInstanceOf(InvalidMemberLocationUpdateException.class);
            assertThatThrownBy(() -> service.execute(new UpdateMemberLocationCommand(HEAD_ADMIN, 5L, "  ", null)))
                    .isInstanceOf(InvalidMemberLocationUpdateException.class);
            verifyNoInteractions(members, places);
        }

        @Test
        @DisplayName("it_대상 회원의 현재 지점이 요청자 범위 밖이면 403 예외를 던진다")
        void it_rejects_target_member_outside_scope() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OTHER_PLACE);

            assertThatThrownBy(() -> service.execute(new UpdateMemberLocationCommand(PLACE_ADMIN, 5L, "수완동", null)))
                    .isInstanceOf(AdminPlaceMismatchException.class);
            verify(members, never()).changeLocation(anyLong(), any(), any());
        }

        @Test
        @DisplayName("it_새 지점이 요청자 범위 밖이면 403 예외를 던진다")
        void it_rejects_new_place_outside_scope() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);
            when(places.requirePlace(OTHER_PLACE)).thenReturn(OTHER_PLACE);
            when(places.requirePlace(2)).thenReturn(2);

            assertThatThrownBy(() -> service.execute(new UpdateMemberLocationCommand(HEAD_ADMIN, 5L, null, OTHER_PLACE)))
                    .isInstanceOf(AdminPlaceMismatchException.class);
            assertThatThrownBy(() -> service.execute(new UpdateMemberLocationCommand(PLACE_ADMIN, 5L, null, 2)))
                    .isInstanceOf(AdminPlaceMismatchException.class);
            verify(members, never()).changeLocation(anyLong(), any(), any());
        }

        @Test
        @DisplayName("it_존재하지 않는 지점이면 404 PlaceNotFoundException 을 던진다")
        void it_throws_place_not_found_when_place_missing() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);
            when(places.requirePlace(999)).thenThrow(new PlaceNotFoundException());

            assertThatThrownBy(() -> service.execute(new UpdateMemberLocationCommand(HEAD_ADMIN, 5L, null, 999)))
                    .isInstanceOf(PlaceNotFoundException.class);
            verify(members, never()).changeLocation(anyLong(), any(), any());
        }

        @Test
        @DisplayName("it_존재하지 않는 동이면 404 DongNotFoundException 을 던진다")
        void it_throws_dong_not_found_when_dong_missing() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);
            when(places.requireDongIdByName("없는동")).thenThrow(new DongNotFoundException());

            assertThatThrownBy(() -> service.execute(new UpdateMemberLocationCommand(HEAD_ADMIN, 5L, "없는동", null)))
                    .isInstanceOf(DongNotFoundException.class);
            verify(members, never()).changeLocation(anyLong(), any(), any());
        }

        @Test
        @DisplayName("it_코디네이터를 정원이 찬 다른 지점으로 옮기면 409 예외를 던진다")
        void it_rejects_moving_place_admin_when_target_place_limit_exceeded() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);
            when(places.requirePlace(2)).thenReturn(2);
            when(members.isPlaceAdmin(5L)).thenReturn(true);
            when(members.countPlaceAdminsExcludingMember(2, 5L)).thenReturn(2L);

            assertThatThrownBy(() -> service.execute(new UpdateMemberLocationCommand(HEAD_ADMIN, 5L, null, 2)))
                    .isInstanceOf(PlaceAdminLimitExceededException.class);
            verify(members, never()).changeLocation(anyLong(), any(), any());
        }

        @Test
        @DisplayName("it_코디네이터가 1명인 다른 지점으로 코디네이터 이동은 허용한다")
        void it_allows_moving_place_admin_when_target_place_has_one_place_admin() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);
            when(places.requirePlace(2)).thenReturn(2);
            when(members.isPlaceAdmin(5L)).thenReturn(true);
            when(members.countPlaceAdminsExcludingMember(2, 5L)).thenReturn(1L);

            service.execute(new UpdateMemberLocationCommand(HEAD_ADMIN, 5L, null, 2));

            verify(members).changeLocation(5L, null, 2);
        }

        @Test
        @DisplayName("it_일반 회원은 새 지점 코디네이터 정원과 무관하게 이동한다")
        void it_moves_regular_member_regardless_of_place_admin_limit() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);
            when(places.requirePlace(2)).thenReturn(2);
            when(members.isPlaceAdmin(5L)).thenReturn(false);

            service.execute(new UpdateMemberLocationCommand(HEAD_ADMIN, 5L, null, 2));

            verify(members, never()).countPlaceAdminsExcludingMember(any(), anyLong());
            verify(members).changeLocation(5L, null, 2);
        }

        @Test
        @DisplayName("it_코디네이터의 지점을 현재 지점과 같게 지정하면 정원 검사 없이 수정한다")
        void it_skips_place_admin_limit_check_when_updating_same_place() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);
            when(places.requirePlace(OWN_PLACE)).thenReturn(OWN_PLACE);
            when(members.isPlaceAdmin(5L)).thenReturn(true);

            service.execute(new UpdateMemberLocationCommand(HEAD_ADMIN, 5L, null, OWN_PLACE));

            verify(members, never()).countPlaceAdminsExcludingMember(any(), anyLong());
            verify(members).changeLocation(5L, null, OWN_PLACE);
        }

        @Test
        @DisplayName("it_코디네이터의 동만 수정하면 정원 검사 없이 동만 수정한다")
        void it_updates_dong_only_for_place_admin_without_limit_check() {
            givenAdmins(members, places);
            givenMemberPlace(members, 5L, OWN_PLACE);
            when(places.requireDongIdByName("수완동")).thenReturn(11);
            when(members.isPlaceAdmin(5L)).thenReturn(true);

            service.execute(new UpdateMemberLocationCommand(HEAD_ADMIN, 5L, "수완동", null));

            verify(members, never()).countPlaceAdminsExcludingMember(any(), anyLong());
            verify(members).changeLocation(5L, 11, null);
        }
    }
}
