-- MySQL 8. Preserve the IDs already held by open review screens.
UPDATE doctor
SET review_id = UUID()
WHERE account_status = 'PENDING'
  AND (review_id IS NULL OR TRIM(review_id) = '');
