package team.startup.gwangsan.domain.post.exception;

import team.startup.gwangsan.domain.common.exception.ErrorCode;
import team.startup.gwangsan.domain.common.exception.GlobalException;

public class InvalidProductGwangsanException extends GlobalException {
    public InvalidProductGwangsanException() {
        super(ErrorCode.INVALID_PRODUCT_GWANGSAN);
    }
}
