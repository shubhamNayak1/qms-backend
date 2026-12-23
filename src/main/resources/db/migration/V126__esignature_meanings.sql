-- The application signs three more kinds of act than V43 allowed, so each of
-- them failed with a constraint error: reopening a closed record, unlocking a
-- user account, and activating a workflow version. Keep this list in step with
-- EsignatureService.ALLOWED_MEANINGS.
ALTER TABLE qms_esignatures DROP CONSTRAINT IF EXISTS qms_esignatures_meaning_check;
ALTER TABLE qms_esignatures ADD CONSTRAINT qms_esignatures_meaning_check
    CHECK (meaning IN ('APPROVAL', 'REVIEW', 'AUTHORSHIP', 'RESPONSIBILITY', 'VERIFICATION',
                       'REJECTION', 'REOPEN', 'ADMIN_UNLOCK', 'WORKFLOW_ACTIVATE'));
