-- MySQL 8. Timestamps in epoch milliseconds. Existing visits start with no arrival recorded.
ALTER TABLE appointment_booking
    ADD COLUMN checked_in_at BIGINT NULL,
    ADD COLUMN consultation_started_at BIGINT NULL;
