CREATE TABLE visit_change_request (
    id VARCHAR(36) PRIMARY KEY,
    booking_id BINARY(16) NOT NULL,
    original_slot VARCHAR(255) NOT NULL,
    proposed_slot VARCHAR(255) NOT NULL,
    original_time DATETIME NOT NULL,
    proposed_time DATETIME NOT NULL,
    requested_by VARCHAR(255) NOT NULL,
    requester_role VARCHAR(16) NOT NULL,
    patient_account VARCHAR(255) NOT NULL,
    decision VARCHAR(20) NOT NULL,
    requested_at BIGINT NOT NULL,
    expires_at BIGINT NOT NULL,
    decided_at BIGINT,
    decided_by VARCHAR(255),
    INDEX ix_change_owner (patient_account,decision,expires_at),
    INDEX ix_change_booking (booking_id,decision),
    INDEX ix_change_expiry (decision,expires_at)
);
