package team.startup.gwangsan.application.admin.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.admin.data.UpdateMemberLocationCommand;
import team.startup.gwangsan.application.admin.port.in.UpdateMemberLocationUseCase;
import team.startup.gwangsan.application.admin.port.out.AdminMemberPort;
import team.startup.gwangsan.application.admin.port.out.AdminPlacePort;
import team.startup.gwangsan.domain.admin.exception.InvalidMemberLocationUpdateException;
import team.startup.gwangsan.domain.admin.policy.AdminPlaceScope;

@Service
@RequiredArgsConstructor
public class UpdateMemberLocationService implements UpdateMemberLocationUseCase {

    private final AdminScopeResolver adminScopeResolver;
    private final AdminMemberPort adminMemberPort;
    private final AdminPlacePort adminPlacePort;

    @Override
    @Transactional
    public void execute(UpdateMemberLocationCommand command) {
        String dongName = (command.dongName() != null && !command.dongName().isBlank())
                ? command.dongName()
                : null;
        Integer newPlaceId = command.placeId();
        if (dongName == null && newPlaceId == null) {
            throw new InvalidMemberLocationUpdateException();
        }

        AdminPlaceScope scope = adminScopeResolver.resolve(command.actor());
        adminMemberPort.requireMember(command.memberId());
        scope.validate(adminMemberPort.loadPlace(command.memberId()).placeId());

        if (newPlaceId != null) {
            adminPlacePort.requirePlace(newPlaceId);
            scope.validate(newPlaceId);
        }
        Integer newDongId = dongName != null ? adminPlacePort.requireDongIdByName(dongName) : null;

        adminMemberPort.changeLocation(command.memberId(), newDongId, newPlaceId);
    }
}
