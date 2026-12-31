ALTER TABLE appointment_booking
    ADD COLUMN follow_up_fee INT NULL,
    ADD COLUMN follow_up_from DATE NULL,
    ADD COLUMN follow_up_until DATE NULL,
    ADD COLUMN follow_up_reminder DATE NULL,
    ADD INDEX ix_return_reminder (follow_up_reminder, appointment_id);

CREATE TABLE follow_up (
    source_id BINARY(16) PRIMARY KEY,
    revision BIGINT NOT NULL,
    due_date DATE,
    valid_until DATE,
    policy VARCHAR(16),
    discount INT NOT NULL,
    fee INT NOT NULL,
    booking_id BINARY(16) UNIQUE,
    reminder_on DATE,
    INDEX ix_follow_up_reminders (reminder_on, source_id),
    CONSTRAINT fk_follow_up_source FOREIGN KEY (source_id) REFERENCES appointment_booking(appointment_id),
    CONSTRAINT fk_follow_up_booking FOREIGN KEY (booking_id) REFERENCES appointment_booking(appointment_id),
    CONSTRAINT ck_follow_up_window CHECK (valid_until >= due_date),
    CONSTRAINT ck_follow_up_fee CHECK (fee >= 0 AND discount BETWEEN 0 AND 100)
);
