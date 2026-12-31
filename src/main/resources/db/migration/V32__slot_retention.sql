-- MySQL 8. Apply before startup when managing schema migrations manually.
CREATE TABLE IF NOT EXISTS daily_slot_statistics (
  id VARCHAR(36) PRIMARY KEY, doctor_id VARCHAR(255) NOT NULL, slot_date DATE NOT NULL,
  generated_count INT NOT NULL, booked INT NOT NULL, closed_count INT NOT NULL,
  capacity_count INT NOT NULL, deleted_count INT NOT NULL, captured_ms BIGINT NOT NULL,
  CONSTRAINT uq_daily_slot_stats UNIQUE (slot_date, doctor_id)
);
CREATE TABLE IF NOT EXISTS slot_cleanup_job (
  job_id INT PRIMARY KEY, owner_id VARCHAR(36), run_state VARCHAR(20) NOT NULL,
  lease_until BIGINT NOT NULL, started_ms BIGINT NOT NULL, finished_ms BIGINT NOT NULL,
  cutoff_date DATE, eligible_count BIGINT NOT NULL, deleted_count BIGINT NOT NULL,
  held_count BIGINT NOT NULL, snapshot_count BIGINT NOT NULL, preview_only BIT NOT NULL
);

SET @slot_ddl = IF(EXISTS(
    SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='appointment_slot'
    AND (index_name='ix_slot_retention' OR (seq_in_index=1 AND column_name='slot_date'))
), 'SELECT 1', 'CREATE INDEX ix_slot_retention ON appointment_slot(slot_date,doctor_id,slot_id)');
PREPARE slot_stmt FROM @slot_ddl;
EXECUTE slot_stmt;
DEALLOCATE PREPARE slot_stmt;

SET @slot_ddl = IF(EXISTS(
    SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='visit_change_request'
    AND (index_name='ix_change_original_slot' OR (seq_in_index=1 AND column_name='original_slot'))
), 'SELECT 1', 'CREATE INDEX ix_change_original_slot ON visit_change_request(original_slot)');
PREPARE slot_stmt FROM @slot_ddl;
EXECUTE slot_stmt;
DEALLOCATE PREPARE slot_stmt;

SET @slot_ddl = IF(EXISTS(
    SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='visit_change_request'
    AND (index_name='ix_change_proposed_slot' OR (seq_in_index=1 AND column_name='proposed_slot'))
), 'SELECT 1', 'CREATE INDEX ix_change_proposed_slot ON visit_change_request(proposed_slot)');
PREPARE slot_stmt FROM @slot_ddl;
EXECUTE slot_stmt;
DEALLOCATE PREPARE slot_stmt;

SET @slot_ddl = IF(EXISTS(
    SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='payment'
    AND (index_name='ix_payment_checkout_window' OR (seq_in_index=1 AND column_name='checkout_slot'))
), 'SELECT 1', 'CREATE INDEX ix_payment_checkout_window ON payment(checkout_slot,order_created_ms)');
PREPARE slot_stmt FROM @slot_ddl;
EXECUTE slot_stmt;
DEALLOCATE PREPARE slot_stmt;

SET @slot_ddl = IF(EXISTS(
    SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='appointment_booking'
    AND (index_name='ix_booking_slot_cleanup' OR (seq_in_index=1 AND column_name='slot_id'))
), 'SELECT 1', 'CREATE INDEX ix_booking_slot_cleanup ON appointment_booking(slot_id)');
PREPARE slot_stmt FROM @slot_ddl;
EXECUTE slot_stmt;
DEALLOCATE PREPARE slot_stmt;
