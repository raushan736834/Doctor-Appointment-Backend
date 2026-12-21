ALTER TABLE appointment_booking ADD COLUMN completed_at BIGINT, ADD COLUMN completed_by VARCHAR(255);
CREATE TABLE credential_review (
 id VARCHAR(36) PRIMARY KEY, email VARCHAR(255) NOT NULL, section VARCHAR(32) NOT NULL,
 previous_json LONGTEXT NOT NULL, proposed_json LONGTEXT NOT NULL, decision VARCHAR(32) NOT NULL,
 submitted_at BIGINT NOT NULL, reviewer VARCHAR(255), reviewed_at BIGINT, reason VARCHAR(255),
 INDEX ix_review_pending(decision,submitted_at), INDEX ix_review_owner(email,section,decision)
);
