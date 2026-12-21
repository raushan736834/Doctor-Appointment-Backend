ALTER TABLE users ADD COLUMN user_status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE';
-- Preserve the original complete restriction until an administrator reviews it.
UPDATE users SET user_status='BLOCKED', session_version=session_version+1 WHERE suspended=1;
ALTER TABLE users DROP COLUMN suspended,
 ADD CONSTRAINT chk_patient_status CHECK (user_status IN ('ACTIVE','SUSPENDED','BLOCKED'));
