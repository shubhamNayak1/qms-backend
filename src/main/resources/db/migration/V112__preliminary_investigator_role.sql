-- Stage 15A (Batch-11) — Preliminary Investigator role.
--
-- TRackQS carves out a distinct role for the person who performs the
-- initial scoping / triage of an Incident or Deviation before the full
-- investigation (HOD Assessment) begins. This person reads the report,
-- decides whether it is reportable, picks the applicable SOP, and — for
-- Incidents — recommends whether to branch into Deviation or Retest.
--
-- At the backend permission layer, they need the same read + narrative-
-- update rights as REVIEWER on QMS records; the stage transition itself
-- is still gated by status (PENDING_PRELIM_INVESTIGATION → onward) and
-- not by the role alone, so we grant the same permission set as REVIEWER
-- to start; an admin can prune later.

INSERT INTO roles (name, display_name, description, is_system_role, is_deleted, created_at, created_by)
VALUES ('PRELIMINARY_INVESTIGATOR',
        'Preliminary Investigator',
        'First-pass investigator who triages Incidents / Deviations before the HOD assessment',
        TRUE, FALSE, NOW(), 'SYSTEM')
ON CONFLICT (name) DO NOTHING;

-- Grant the same permissions as REVIEWER so the new role can read /
-- update narrative fields on Incidents and Deviations from day one.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r_new.id, rp.permission_id
  FROM roles r_new
  JOIN roles r_src       ON r_src.name = 'REVIEWER'
  JOIN role_permissions rp ON rp.role_id = r_src.id
 WHERE r_new.name = 'PRELIMINARY_INVESTIGATOR'
ON CONFLICT DO NOTHING;
