package team.startup.gwangsan.domain.image.exception;

import team.startup.gwangsan.domain.common.exception.ErrorCode;
import team.startup.gwangsan.domain.common.exception.GlobalException;

public class ImageDeleteForbiddenException extends GlobalException {
    public ImageDeleteForbiddenException() {
        super(ErrorCode.IMAGE_DELETE_FORBIDDEN);
    }
}
