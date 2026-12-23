-- Align legacy Hibernate ENUM columns with the V15 broadcast job schema.
ALTER TABLE broadcast_job MODIFY COLUMN state VARCHAR(20) NOT NULL;
