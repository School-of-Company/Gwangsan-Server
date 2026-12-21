CREATE TABLE tbl_chat_push_outbox (
    outbox_id     BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    message_id    BIGINT       NOT NULL,
    recipient_id  BIGINT       NOT NULL,
    room_id       BIGINT       NOT NULL,
    status        VARCHAR(16)  NOT NULL,
    attempt_count INT          NOT NULL DEFAULT 0,
    next_retry_at DATETIME(6)  NULL,
    lease_until   DATETIME(6)  NULL,
    sent_at       DATETIME(6)  NULL,
    last_error    VARCHAR(500) NULL,
    created_at    DATETIME(6)  NOT NULL,
    updated_at    DATETIME(6)  NOT NULL,
    CONSTRAINT uk_chat_push_outbox_message_id UNIQUE (message_id),
    INDEX idx_chat_push_outbox_pending (status, next_retry_at, outbox_id),
    INDEX idx_chat_push_outbox_lease (status, lease_until, outbox_id),
    INDEX idx_chat_push_outbox_cleanup_sent (status, sent_at),
    INDEX idx_chat_push_outbox_cleanup_failed (status, updated_at)
);
