-- Emails are skipped while no mail server is set. SKIPPED_DIGEST was used by the app but refused here.
ALTER TABLE qms_email_delivery_log DROP CONSTRAINT IF EXISTS qms_email_delivery_log_outcome_check;
ALTER TABLE qms_email_delivery_log ADD CONSTRAINT qms_email_delivery_log_outcome_check
    CHECK (outcome IN ('SENT', 'FAILED', 'SKIPPED_DISABLED', 'SKIPPED_NO_RECIPIENT', 'SKIPPED_DIGEST', 'SKIPPED_NO_SERVER'));
