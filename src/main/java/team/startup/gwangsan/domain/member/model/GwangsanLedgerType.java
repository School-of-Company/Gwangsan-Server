package team.startup.gwangsan.domain.member.model;

/**
 * 광산 원장 사유. ref_id 와 함께 (type, ref_id, member_id) 유니크 키를 이뤄 같은 사유의 이중 반영을 막는다.
 */
public enum GwangsanLedgerType {
    TRADE_COMPLETE,
    TRADE_CANCEL,
    SIGNUP_REWARD,
    RECOMMENDER_REWARD,
    ADMIN_ADJUST,
    OPENING_BALANCE,
    WITHDRAWAL,
    REJOIN_RESTORE
}
