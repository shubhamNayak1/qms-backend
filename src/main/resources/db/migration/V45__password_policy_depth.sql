-- Phase 2 Block #14 — password-policy depth.
--
--   dictionary_check   enforce the embedded common-password list
--   grace_period_days  after rotation, allow logins for N days (banner shown)
--   lockout_minutes    how long an account stays locked after N failed logins
--   min_strength_score 0-4 score band required (0 = off)
--
-- All default to safe-but-not-disruptive values.

ALTER TABLE password_policies
    ADD COLUMN IF NOT EXISTS dictionary_check   BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS grace_period_days  INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS lockout_minutes    INTEGER NOT NULL DEFAULT 15,
    ADD COLUMN IF NOT EXISTS min_strength_score INTEGER NOT NULL DEFAULT 0;

COMMENT ON COLUMN password_policies.dictionary_check   IS 'Reject the embedded top-N common passwords.';
COMMENT ON COLUMN password_policies.grace_period_days  IS 'After expiry, allow login for N days with a banner.';
COMMENT ON COLUMN password_policies.lockout_minutes    IS 'Minutes to keep an account locked after reaching numberOfLoginAttempts.';
COMMENT ON COLUMN password_policies.min_strength_score IS 'Composition score band 0-4; 0 disables the check.';
