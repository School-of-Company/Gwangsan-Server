package team.startup.gwangsan.domain.post.exception;

import team.startup.gwangsan.domain.common.exception.ErrorCode;
import team.startup.gwangsan.domain.common.exception.GlobalException;

public class ProductNotEditableException extends GlobalException {
    public ProductNotEditableException() {
        super(ErrorCode.PRODUCT_NOT_EDITABLE);
    }
}
