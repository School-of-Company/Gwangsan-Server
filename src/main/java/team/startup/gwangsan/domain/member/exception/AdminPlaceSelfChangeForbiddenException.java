package team.startup.gwangsan.domain.member.exception;

import team.startup.gwangsan.domain.common.exception.ErrorCode;
import team.startup.gwangsan.domain.common.exception.GlobalException;

public class AdminPlaceSelfChangeForbiddenException extends GlobalException {
    public AdminPlaceSelfChangeForbiddenException() {
        super(ErrorCode.ADMIN_PLACE_SELF_CHANGE_FORBIDDEN);
    }
}
