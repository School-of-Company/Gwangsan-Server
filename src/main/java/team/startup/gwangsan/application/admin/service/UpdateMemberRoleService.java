package team.startup.gwangsan.application.admin.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.admin.data.UpdateMemberRoleCommand;
import team.startup.gwangsan.application.admin.port.in.UpdateMemberRoleUseCase;
import team.startup.gwangsan.application.admin.port.out.AdminMemberPort;
import team.startup.gwangsan.domain.admin.exception.HeadAdminRoleAssignmentForbiddenException;
import team.startup.gwangsan.domain.admin.exception.HeadAdminRoleChangeForbiddenException;
import team.startup.gwangsan.domain.admin.exception.PlaceAdminLimitExceededException;
import team.startup.gwangsan.domain.admin.exception.PlaceIdRequiredForPlaceAdminException;
import team.startup.gwangsan.domain.admin.exception.RoleChangeForbiddenException;
import team.startup.gwangsan.domain.admin.policy.AdminPlaceScope;
import team.startup.gwangsan.domain.common.ActorContext;

@Service
@RequiredArgsConstructor
public class UpdateMemberRoleService implements UpdateMemberRoleUseCase {

    private static final int MAX_PLACE_ADMINS_PER_PLACE = 2;

    private final AdminScopeResolver adminScopeResolver;
    private final AdminMemberPort adminMemberPort;

    @Override
    @Transactional
    public void execute(UpdateMemberRoleCommand command) {
        if (command.actor().role() != ActorContext.Role.ROLE_HEAD_ADMIN) {
            throw new RoleChangeForbiddenException();
        }
        if (command.role() == ActorContext.Role.ROLE_HEAD_ADMIN) {
            throw new HeadAdminRoleAssignmentForbiddenException();
        }
        if (command.role() == ActorContext.Role.ROLE_PLACE_ADMIN && command.placeId() == null) {
            throw new PlaceIdRequiredForPlaceAdminException();
        }

        AdminPlaceScope scope = adminScopeResolver.resolve(command.actor());
        adminMemberPort.requireMember(command.memberId());
        // 사무국 역할은 API 로 다시 부여할 수 없으므로, 사무국(본인 포함)의 역할을 바꾸면 복구할 수 없다.
        if (adminMemberPort.isHeadAdmin(command.memberId())) {
            throw new HeadAdminRoleChangeForbiddenException();
        }
        scope.validate(adminMemberPort.loadPlace(command.memberId()).placeId());
        if (command.placeId() != null) {
            scope.validate(command.placeId());
        }
        if (command.role() == ActorContext.Role.ROLE_PLACE_ADMIN
                && adminMemberPort.countPlaceAdminsExcludingMember(command.placeId(), command.memberId()) >= MAX_PLACE_ADMINS_PER_PLACE) {
            throw new PlaceAdminLimitExceededException();
        }
        adminMemberPort.changeRole(command.memberId(), command.role(), command.placeId());
    }
}
