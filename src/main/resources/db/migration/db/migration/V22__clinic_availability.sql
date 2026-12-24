ALTER TABLE doctor ADD COLUMN daily_limit INT NULL, ADD COLUMN schedule_rules TEXT NULL;
ALTER TABLE appointment_slot ADD COLUMN closed_by_schedule BIT NOT NULL DEFAULT 0,
    ADD COLUMN at_capacity BIT NOT NULL DEFAULT 0, ADD COLUMN visit_minutes INT NULL,
    ADD COLUMN day_limit INT NULL;
