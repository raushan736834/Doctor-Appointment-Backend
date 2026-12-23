-- MySQL 8. Run before deploying the appointment desk.
ALTER TABLE appointment_booking ADD COLUMN pending_cancellation_event BIGINT NULL,
 ADD INDEX ix_pending_cancel (pending_cancellation_event);
