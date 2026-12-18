package team.startup.gwangsan.application.member.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import team.startup.gwangsan.application.member.data.UpdateMyDongCommand;
import team.startup.gwangsan.application.member.port.in.UpdateMyDongUseCase;
import team.startup.gwangsan.application.member.port.out.LoadMemberPort;
import team.startup.gwangsan.application.member.port.out.ResolveDongPort;
import team.startup.gwangsan.application.member.port.out.SaveMemberPort;
import team.startup.gwangsan.domain.member.exception.NotFoundMemberDetailException;
import team.startup.gwangsan.domain.member.model.MemberDetail;

@Service
@RequiredArgsConstructor
public class UpdateMyDongService implements UpdateMyDongUseCase {

    private final LoadMemberPort loadMemberPort;
    private final SaveMemberPort saveMemberPort;
    private final ResolveDongPort resolveDongPort;

    @Override
    @Transactional
    public void execute(UpdateMyDongCommand command) {
        Integer dongId = resolveDongPort.requireIdByName(command.dongName());

        MemberDetail detail = loadMemberPort.findDetail(command.actor().memberId())
                .orElseThrow(NotFoundMemberDetailException::new);
        detail.changeDong(dongId);
        saveMemberPort.saveDetail(detail);
    }
}
