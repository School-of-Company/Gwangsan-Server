package team.startup.gwangsan.domain.admin.exception;

import team.startup.gwangsan.domain.common.exception.ErrorCode;
import team.startup.gwangsan.domain.common.exception.GlobalException;

public class HeadAdminRoleAssignmentForbiddenException extends GlobalException {
    public HeadAdminRoleAssignmentForbiddenException() {
        super(ErrorCode.HEAD_ADMIN_ROLE_ASSIGNMENT_FORBIDDEN);
    }
}
