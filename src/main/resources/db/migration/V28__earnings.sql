ALTER TABLE appointment_booking ADD COLUMN agreed_fee INT NULL;
ALTER TABLE payment ADD COLUMN refund_completed_ms BIGINT NULL,
    ADD INDEX ix_payment_refund_completed (refund_completed_ms, appointment_id);

CREATE TABLE cash_receipt (
    appointment_id BINARY(16) PRIMARY KEY,
    receipt_number VARCHAR(36) NOT NULL UNIQUE,
    doctor_id VARCHAR(255) NOT NULL,
    collector VARCHAR(255) NOT NULL,
    collected_at_ms BIGINT NOT NULL,
    amount_paise BIGINT NOT NULL,
    manual_fee BIT NOT NULL,
    CONSTRAINT fk_cash_visit FOREIGN KEY (appointment_id) REFERENCES appointment_booking(appointment_id),
    CONSTRAINT ck_cash_positive CHECK (amount_paise > 0),
    INDEX ix_cash_doctor_time (doctor_id, collected_at_ms)
);
CREATE TABLE fee_change (
    id BINARY(16) PRIMARY KEY,
    doctor_id VARCHAR(255) NOT NULL,
    changed_at_ms BIGINT NOT NULL,
    previous_fee INT NOT NULL,
    new_fee INT NOT NULL,
    INDEX ix_fee_doctor_time (doctor_id, changed_at_ms)
);
