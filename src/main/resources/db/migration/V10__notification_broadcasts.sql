CREATE TABLE broadcast_job (
 id VARCHAR(36) PRIMARY KEY, actor VARCHAR(255) NOT NULL, audience VARCHAR(20) NOT NULL,
 title VARCHAR(255) NOT NULL, message VARCHAR(1000) NOT NULL, state VARCHAR(20) NOT NULL,
 created_at BIGINT NOT NULL, confirmed_at BIGINT, recipients INT NOT NULL, stored INT NOT NULL,
 skipped INT NOT NULL, INDEX ix_job_state(state,created_at), INDEX ix_job_actor(actor,confirmed_at)
);
CREATE TABLE broadcast_target (
 job_id VARCHAR(36) NOT NULL, email VARCHAR(255) NOT NULL,
 PRIMARY KEY(job_id,email), FOREIGN KEY(job_id) REFERENCES broadcast_job(id) ON DELETE CASCADE
);
ALTER TABLE notifications ADD COLUMN broadcast_id VARCHAR(36),
 ADD UNIQUE INDEX uq_broadcast_recipient(broadcast_id,user_email);
