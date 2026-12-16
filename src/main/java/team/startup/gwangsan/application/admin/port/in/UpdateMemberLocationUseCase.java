package team.startup.gwangsan.application.admin.port.in;

import team.startup.gwangsan.application.admin.data.UpdateMemberLocationCommand;

public interface UpdateMemberLocationUseCase {
    void execute(UpdateMemberLocationCommand command);
}
