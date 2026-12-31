-- Existing roles are stored by name. Preserve the original three values.
ALTER TABLE user_roles MODIFY COLUMN role ENUM('USER','DOCTOR','ADMIN','RECEPTIONIST') NOT NULL;
CREATE TABLE clinic_assignment (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, doctor_id VARCHAR(255) NOT NULL,
 clinic_id BIGINT NOT NULL, staff VARCHAR(255) NOT NULL, active BIT NOT NULL,
 UNIQUE KEY uq_staff_scope(doctor_id,clinic_id,staff), INDEX ix_staff_active(staff,active)
);
CREATE TABLE desk_event (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, doctor_id VARCHAR(255) NOT NULL,
 clinic_id BIGINT NOT NULL, actor VARCHAR(255) NOT NULL, operation VARCHAR(255) NOT NULL,
 reference VARCHAR(255), occurred_at BIGINT NOT NULL,
 INDEX ix_desk_history(doctor_id,clinic_id,id)
);
