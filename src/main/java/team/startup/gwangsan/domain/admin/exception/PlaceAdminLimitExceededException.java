package team.startup.gwangsan.domain.admin.exception;

import team.startup.gwangsan.domain.common.exception.ErrorCode;
import team.startup.gwangsan.domain.common.exception.GlobalException;

public class PlaceAdminLimitExceededException extends GlobalException {
    public PlaceAdminLimitExceededException() {
        super(ErrorCode.PLACE_ADMIN_LIMIT_EXCEEDED);
    }
}
