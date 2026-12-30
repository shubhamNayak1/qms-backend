-- Entries with more than 500 characters could not be saved, so a change with a long description was missing from the audit trail.
ALTER TABLE audit_logs         ALTER COLUMN description TYPE TEXT;
ALTER TABLE audit_logs_archive ALTER COLUMN description TYPE TEXT;
