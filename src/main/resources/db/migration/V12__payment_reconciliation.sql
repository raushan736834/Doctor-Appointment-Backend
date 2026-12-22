-- Stop old workers before upgrade. Existing unresolved orders are polled on rollout.
ALTER TABLE payment
  ADD COLUMN order_created_ms BIGINT,
  ADD COLUMN reconcile_after_ms BIGINT,
  ADD COLUMN reconcile_token VARCHAR(36),
  ADD COLUMN review_reason VARCHAR(64),
  ADD COLUMN refund_started_ms BIGINT,
  ADD COLUMN reconcile_failures INT NOT NULL DEFAULT 0,
  ADD INDEX ix_payment_due (review_reason, reconcile_after_ms, refund_status);
