ALTER TABLE doctor_rating
    MODIFY COLUMN review VARCHAR(1000) NULL,
    ADD COLUMN publish_comment BIT NOT NULL DEFAULT 0,
    ADD COLUMN reply_code VARCHAR(32) NULL,
    ADD COLUMN report_reason VARCHAR(32) NULL,
    ADD COLUMN reported_at DATETIME(6) NULL,
    ADD COLUMN moderation VARCHAR(32) NULL,
    ADD INDEX ix_doctor_reviews (doctor_id, created_at, id),
    ADD INDEX ix_doctor_stars (doctor_id, rating, created_at, id),
    ADD INDEX ix_review_moderation (moderation, reported_at, id);
