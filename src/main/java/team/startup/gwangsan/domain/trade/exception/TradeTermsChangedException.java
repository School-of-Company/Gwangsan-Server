package team.startup.gwangsan.domain.trade.exception;

import team.startup.gwangsan.domain.common.exception.ErrorCode;
import team.startup.gwangsan.domain.common.exception.GlobalException;

public class TradeTermsChangedException extends GlobalException {
    public TradeTermsChangedException() {
        super(ErrorCode.TRADE_TERMS_CHANGED);
    }
}
