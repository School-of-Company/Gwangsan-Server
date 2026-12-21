package team.startup.gwangsan.domain.admin.exception;

import team.startup.gwangsan.domain.common.exception.ErrorCode;
import team.startup.gwangsan.domain.common.exception.GlobalException;

public class HeadAdminRoleChangeForbiddenException extends GlobalException {
    public HeadAdminRoleChangeForbiddenException() {
        super(ErrorCode.HEAD_ADMIN_ROLE_CHANGE_FORBIDDEN);
    }
}
