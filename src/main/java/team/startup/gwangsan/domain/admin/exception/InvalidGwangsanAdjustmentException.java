package team.startup.gwangsan.domain.admin.exception;

import team.startup.gwangsan.domain.common.exception.ErrorCode;
import team.startup.gwangsan.domain.common.exception.GlobalException;

public class InvalidGwangsanAdjustmentException extends GlobalException {
    public InvalidGwangsanAdjustmentException() {
        super(ErrorCode.INVALID_GWANGSAN_ADJUSTMENT);
    }
}
