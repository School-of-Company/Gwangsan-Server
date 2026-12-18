package team.startup.gwangsan.domain.admin.exception;

import team.startup.gwangsan.domain.common.exception.ErrorCode;
import team.startup.gwangsan.domain.common.exception.GlobalException;

public class RoleChangeForbiddenException extends GlobalException {
    public RoleChangeForbiddenException() {
        super(ErrorCode.ROLE_CHANGE_FORBIDDEN);
    }
}
