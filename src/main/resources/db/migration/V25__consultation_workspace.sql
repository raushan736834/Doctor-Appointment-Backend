-- MySQL 8. Use a migration principal separate from the application user.
CREATE TABLE consultation_draft (
 visit_id BINARY(16) PRIMARY KEY,
 doctor_id VARCHAR(255) NOT NULL,
 patient_id VARCHAR(36) NOT NULL,
 edit_number BIGINT NOT NULL,
 saved_at BIGINT NOT NULL,
 body LONGTEXT NULL
);
CREATE TABLE signed_consultation (
 id VARCHAR(36) PRIMARY KEY,
 visit_id BINARY(16) NOT NULL,
 revision INT NOT NULL,
 payload LONGTEXT NOT NULL,
 seal VARCHAR(128) NOT NULL,
 UNIQUE KEY uq_signed_revision(visit_id,revision),
 CONSTRAINT fk_signed_visit FOREIGN KEY(visit_id) REFERENCES appointment_booking(appointment_id) ON DELETE RESTRICT
);
CREATE TABLE consultation_audit (
 id VARCHAR(36) PRIMARY KEY,
 visit_id BINARY(16) NOT NULL,
 actor VARCHAR(255) NOT NULL,
 operation VARCHAR(48) NOT NULL,
 occurred_at BIGINT NOT NULL,
 INDEX ix_consult_audit(visit_id,occurred_at)
);
CREATE TRIGGER signed_no_update BEFORE UPDATE ON signed_consultation FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Signed records are append only';
CREATE TRIGGER signed_no_delete BEFORE DELETE ON signed_consultation FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Signed records are retained';
CREATE TRIGGER consult_audit_no_update BEFORE UPDATE ON consultation_audit FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Audit entries are append only';
CREATE TRIGGER consult_audit_no_delete BEFORE DELETE ON consultation_audit FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Audit entries are retained';
