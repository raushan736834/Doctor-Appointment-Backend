ALTER TABLE doctor ADD COLUMN paused_on DATE NULL,
    ADD COLUMN token_day DATE NULL, ADD COLUMN last_token INT NOT NULL DEFAULT 0;
ALTER TABLE appointment_booking ADD COLUMN queue_token INT NULL,
    ADD COLUMN consultation_status VARCHAR(32) NOT NULL DEFAULT 'SCHEDULED';
UPDATE appointment_booking SET consultation_status = CASE
    WHEN status='COMPLETED' THEN 'COMPLETED'
    WHEN consultation_started_at IS NOT NULL THEN 'IN_CONSULTATION'
    ELSE 'WAITING' END
WHERE status='COMPLETED' OR checked_in_at IS NOT NULL OR consultation_started_at IS NOT NULL;
