-- MySQL 8. Validate existing catalog names before changing persistent tables.
CREATE TEMPORARY TABLE catalog_names (
 name VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci PRIMARY KEY
);
INSERT INTO catalog_names SELECT NULLIF(TRIM(specialist),'') FROM specialist;
INSERT INTO catalog_names SELECT DISTINCT TRIM(CONVERT(specialization USING utf8mb4)) COLLATE utf8mb4_0900_as_ci
 FROM doctor_professional WHERE TRIM(specialization) <> ''
 ON DUPLICATE KEY UPDATE name=catalog_names.name;
INSERT INTO catalog_names SELECT DISTINCT TRIM(CONVERT(specialization USING utf8mb4)) COLLATE utf8mb4_0900_as_ci
 FROM doctor_profile WHERE TRIM(specialization) <> ''
 ON DUPLICATE KEY UPDATE name=catalog_names.name;
UPDATE specialist SET specialist=TRIM(specialist);
ALTER TABLE specialist MODIFY specialist VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL,
 ADD COLUMN active BIT NOT NULL DEFAULT 1, ADD CONSTRAINT uq_specialist_name UNIQUE(specialist);
INSERT INTO specialist(specialist) SELECT n.name FROM catalog_names n LEFT JOIN specialist s ON s.specialist=n.name WHERE s.id IS NULL;
DROP TEMPORARY TABLE catalog_names;
ALTER TABLE doctor_professional ADD COLUMN specialist_id INT, ADD CONSTRAINT fk_prof_catalog FOREIGN KEY(specialist_id) REFERENCES specialist(id);
ALTER TABLE doctor_profile ADD COLUMN specialist_id INT, ADD CONSTRAINT fk_directory_catalog FOREIGN KEY(specialist_id) REFERENCES specialist(id);
UPDATE doctor_professional d JOIN specialist s ON s.specialist=TRIM(CONVERT(d.specialization USING utf8mb4)) COLLATE utf8mb4_0900_as_ci SET d.specialist_id=s.id;
UPDATE doctor_profile d JOIN specialist s ON s.specialist=TRIM(CONVERT(d.specialization USING utf8mb4)) COLLATE utf8mb4_0900_as_ci SET d.specialist_id=s.id;
-- Preserve original text for rollback inspection. New writes use specialist_id only.
