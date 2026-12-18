package team.startup.gwangsan.application.member.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.member.data.UpdateMyPlaceCommand;
import team.startup.gwangsan.application.member.port.in.UpdateMyPlaceUseCase;
import team.startup.gwangsan.application.member.port.out.LoadMemberPort;
import team.startup.gwangsan.application.member.port.out.SaveMemberPort;
import team.startup.gwangsan.application.member.port.out.ValidatePlacePort;
import team.startup.gwangsan.domain.common.ActorContext;
import team.startup.gwangsan.domain.member.exception.AdminPlaceSelfChangeForbiddenException;
import team.startup.gwangsan.domain.member.exception.NotFoundMemberDetailException;
import team.startup.gwangsan.domain.member.model.MemberDetail;

@Service
@RequiredArgsConstructor
public class UpdateMyPlaceService implements UpdateMyPlaceUseCase {

    private final LoadMemberPort loadMemberPort;
    private final SaveMemberPort saveMemberPort;
    private final ValidatePlacePort validatePlacePort;

    @Override
    @Transactional
    public void execute(UpdateMyPlaceCommand command) {
        // 관리자의 관할은 자기 지점에서 계산되므로, 본인 지점 변경은 관할 확대가 된다. 지점 이동은 사무국의 역할 변경으로만 한다.
        if (command.actor().role() != ActorContext.Role.ROLE_USER) {
            throw new AdminPlaceSelfChangeForbiddenException();
        }
        validatePlacePort.requireExists(command.placeId());

        MemberDetail detail = loadMemberPort.findDetail(command.actor().memberId())
                .orElseThrow(NotFoundMemberDetailException::new);
        detail.changePlace(command.placeId());
        saveMemberPort.saveDetail(detail);
    }
}
