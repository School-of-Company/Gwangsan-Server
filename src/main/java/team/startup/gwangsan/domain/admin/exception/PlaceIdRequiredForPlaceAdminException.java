package team.startup.gwangsan.domain.admin.exception;

import team.startup.gwangsan.domain.common.exception.ErrorCode;
import team.startup.gwangsan.domain.common.exception.GlobalException;

public class PlaceIdRequiredForPlaceAdminException extends GlobalException {
    public PlaceIdRequiredForPlaceAdminException() {
        super(ErrorCode.PLACE_ID_REQUIRED_FOR_PLACE_ADMIN);
    }
}
