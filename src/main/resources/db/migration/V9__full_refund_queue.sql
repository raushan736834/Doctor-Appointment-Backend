-- Existing Hibernate installations may have a native MySQL enum.
ALTER TABLE payment MODIFY COLUMN refund_status ENUM('NOT_REQUIRED','INITIATED','COMPLETED','FAILED','QUEUED');
