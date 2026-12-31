-- Closing route Initiator, HOD, QA, Head QA: QA reviews the verification of deviations and incidents too.
INSERT INTO permissions (name, display_name, module, description, is_deleted, created_at, created_by)
SELECT x.code, x.label, x.module, 'Verification Review: Review the verification, or send it back to the department. Works on: all departments.', FALSE, NOW(), 'SYSTEM'
FROM (VALUES ('DEVIATION_QA_VERIFICATION_REVIEW', 'QA Deviation Verification Review', 'QMS_DEVIATION'),
             ('INCIDENT_QA_VERIFICATION_REVIEW',  'QA Incident Verification Review',  'QMS_INCIDENT')) AS x(code, label, module)
WHERE NOT EXISTS (SELECT 1 FROM permissions p WHERE p.name = x.code);

-- Whoever reviews CAPA verifications today does the same here.
INSERT INTO role_permissions (role_id, permission_id)
SELECT rp.role_id, n.id
FROM role_permissions rp
JOIN permissions c ON c.id = rp.permission_id AND c.name = 'CAPA_QA_VERIFICATION_REVIEW'
JOIN permissions n ON n.name IN ('DEVIATION_QA_VERIFICATION_REVIEW', 'INCIDENT_QA_VERIFICATION_REVIEW')
ON CONFLICT DO NOTHING;
