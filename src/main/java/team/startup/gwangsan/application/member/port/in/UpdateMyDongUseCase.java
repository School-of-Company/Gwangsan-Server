package team.startup.gwangsan.application.member.port.in;

import team.startup.gwangsan.application.member.data.UpdateMyDongCommand;

public interface UpdateMyDongUseCase {

    void execute(UpdateMyDongCommand command);
}
