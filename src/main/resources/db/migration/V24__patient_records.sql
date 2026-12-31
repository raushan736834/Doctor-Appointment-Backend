-- MySQL 8. Pause booking writes during this migration. Every legacy visit gets its own identity.
CREATE TABLE patient_identity (
 id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 owner_email VARCHAR(255) NOT NULL,
 display_name VARCHAR(255) NOT NULL,
 identity_kind VARCHAR(16) NOT NULL,
 INDEX ix_identity_owner(owner_email,identity_kind)
);
ALTER TABLE appointment_booking ADD COLUMN patient_identity_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL;
SET @hd_previous_safe_updates=@@SESSION.SQL_SAFE_UPDATES;
SET SESSION SQL_SAFE_UPDATES=0;
UPDATE appointment_booking SET patient_identity_id=BIN_TO_UUID(RANDOM_BYTES(16)) WHERE patient_identity_id IS NULL;
SET SESSION SQL_SAFE_UPDATES=@hd_previous_safe_updates;
INSERT INTO patient_identity(id,owner_email,display_name,identity_kind)
 SELECT patient_identity_id,COALESCE(email,''),COALESCE(NULLIF(TRIM(full_name),''),'Patient'),
 CASE WHEN selected_patient='OTHER' THEN 'OTHER' ELSE 'LEGACY' END
 FROM appointment_booking;
ALTER TABLE appointment_booking ADD INDEX ix_booking_identity(patient_identity_id,status),
 ADD CONSTRAINT fk_visit_patient FOREIGN KEY(patient_identity_id) REFERENCES patient_identity(id);
CREATE TABLE clinical_entry (
 id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 patient_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 doctor_id VARCHAR(255) NOT NULL,
 visit_id BINARY(16) NOT NULL,
 kind VARCHAR(24) NOT NULL,
 content TEXT NOT NULL,
 follow_up DATE NULL,
 recorded_at BIGINT NOT NULL,
 file_type VARCHAR(32) NULL,
 attachment LONGBLOB NULL,
 CONSTRAINT fk_entry_identity FOREIGN KEY(patient_id) REFERENCES patient_identity(id),
 INDEX ix_clinical_scope(doctor_id,patient_id,recorded_at)
);
