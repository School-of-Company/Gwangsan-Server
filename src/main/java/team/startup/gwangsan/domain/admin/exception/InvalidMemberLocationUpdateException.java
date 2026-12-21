package team.startup.gwangsan.domain.admin.exception;

import team.startup.gwangsan.domain.common.exception.ErrorCode;
import team.startup.gwangsan.domain.common.exception.GlobalException;

public class InvalidMemberLocationUpdateException extends GlobalException {
    public InvalidMemberLocationUpdateException() {
        super(ErrorCode.INVALID_MEMBER_LOCATION_UPDATE);
    }
}
