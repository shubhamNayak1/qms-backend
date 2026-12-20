-- 21 CFR Part 11: every create / update / disable / void / workflow change
-- is electronically signed (password + reason). The audit trail keeps the
-- signer's reason and what was signed with each entry, so reports can show
-- why a record was created or changed.
ALTER TABLE audit_logs
    ADD COLUMN IF NOT EXISTS signature_reason  VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS signature_meaning VARCHAR(200);
ALTER TABLE audit_logs_archive
    ADD COLUMN IF NOT EXISTS signature_reason  VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS signature_meaning VARCHAR(200);
