CREATE TABLE prescription_revision (
    id VARCHAR(36) PRIMARY KEY,
    visit_id BINARY(16) NOT NULL,
    revision INT NOT NULL,
    payload LONGTEXT NOT NULL,
    seal VARCHAR(128) NOT NULL,
    CONSTRAINT uq_rx_visit_revision UNIQUE (visit_id, revision),
    CONSTRAINT fk_rx_visit FOREIGN KEY (visit_id)
        REFERENCES appointment_booking(appointment_id) ON DELETE RESTRICT
);

CREATE TABLE prescription_template (
    id VARCHAR(36) PRIMARY KEY,
    doctor_id VARCHAR(255) NOT NULL,
    name VARCHAR(80) NOT NULL,
    body LONGTEXT NOT NULL,
    CONSTRAINT uq_rx_template_name UNIQUE (doctor_id, name)
);

CREATE TRIGGER prescription_no_update BEFORE UPDATE ON prescription_revision FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Prescription revisions are append only';

CREATE TRIGGER prescription_no_delete BEFORE DELETE ON prescription_revision FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Prescription revisions are retained';
