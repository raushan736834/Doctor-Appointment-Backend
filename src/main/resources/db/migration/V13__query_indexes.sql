-- MySQL 8.0.18+ after V12. See QUERY-INDEXES.md for preflight and rollback.
ALTER TABLE notifications ADD INDEX ix_notification_feed(user_email,created_at), ADD INDEX ix_notification_unread(user_email,is_read);
CREATE INDEX ix_specialist_city ON doctor_profile(specialist_id,(lower(city)));
ALTER TABLE broadcast_job ADD INDEX ix_broadcast_queue(state,confirmed_at), ADD INDEX ix_broadcast_history(confirmed_at);
CREATE INDEX ix_booking_status ON appointment_booking(status);
CREATE INDEX ix_unbooked_checks ON payment(appointment_id,payment_id,review_reason,reconcile_after_ms);
