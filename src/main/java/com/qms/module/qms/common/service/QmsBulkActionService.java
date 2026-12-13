package com.qms.module.qms.common.service;

import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.capa.repository.CapaRepository;
import com.qms.module.qms.common.dto.BulkActionRequest;
import com.qms.module.qms.common.dto.BulkActionResult;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.common.enums.QmsStatus;
import com.qms.module.qms.common.workflow.QmsWorkflowEngine;
import com.qms.module.qms.deviation.entity.Deviation;
import com.qms.module.qms.deviation.repository.DeviationRepository;
import com.qms.module.qms.incident.entity.Incident;
import com.qms.module.qms.incident.repository.IncidentRepository;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Block #27 — bulk actions across QMS record types.
 *
 * Each row runs in its own tx so one failure doesn't roll the whole batch
 * back; the result object collects per-id success/failure for the UI to
 * render. Supports CLOSE and CANCEL (status transition through the normal
 * workflow engine, so Part-11 audit still fires per row) and REASSIGN
 * (owner-only field change, same audit).
 *
 * This service covers CAPA, Deviation and Incident today — the pattern
 * extends to Change Control and Market Complaint by adding the matching
 * repo + record-type branch; those two blocks are left for follow-up to
 * keep this change reviewable.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QmsBulkActionService {

    private final CapaRepository                                                 capaRepo;
    private final DeviationRepository                                            deviationRepo;
    private final IncidentRepository                                             incidentRepo;
    // Phase 4 Stage 8H — per-record owner swap now covers CC + MC too.
    private final com.qms.module.qms.changecontrol.repository.ChangeControlRepository changeControlRepo;
    private final com.qms.module.qms.complaint.repository.MarketComplaintRepository  marketComplaintRepo;
    private final UserRepository                                                 userRepo;
    private final QmsWorkflowEngine                                              workflowEngine;

    public BulkActionResult run(String recordType, BulkActionRequest req) {
        BulkActionResult out = BulkActionResult.builder().build();
        if (req.getIds() == null || req.getIds().isEmpty()) return out;

        for (Long id : req.getIds()) {
            try {
                applyOne(recordType, id, req);
                out.add(id, true, "ok");
            } catch (Exception ex) {
                log.warn("Bulk {} {} id={} failed: {}", req.getAction(), recordType, id, ex.getMessage());
                out.add(id, false, ex.getMessage());
            }
        }
        return out;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    protected void applyOne(String recordType, Long id, BulkActionRequest req) {
        QmsRecord rec = loadRecord(recordType, id);
        switch (req.getAction()) {
            case "CLOSE", "CANCEL" -> {
                workflowEngine.transition(rec, QmsStatus.valueOf(req.getTargetStatus()), req.getComment());
                saveRecord(recordType, rec);
            }
            case "REASSIGN" -> {
                Long newId = req.getReassignToUserId();
                if (newId == null) throw new IllegalArgumentException("reassignToUserId is required.");
                if (req.getComment() == null || req.getComment().isBlank()) {
                    // Phase 4 Stage 8H — audit reason is mandatory for a
                    // per-record owner swap so the trail explains WHY,
                    // not just WHO.
                    throw new IllegalArgumentException("A reassign reason (comment) is required.");
                }
                User u = userRepo.findById(newId)
                        .orElseThrow(() -> new IllegalArgumentException("Reassignee " + newId + " not found."));

                String previousOwner = rec.getAssignedToName() == null ? "—" : rec.getAssignedToName();
                rec.setAssignedToId(u.getId());
                rec.setAssignedToName(u.getFullName());

                // Write a status-history entry so the audit UI shows the
                // reassignment next to other transitions. Status is
                // unchanged; action is REASSIGN.
                workflowEngine.appendReassignHistory(rec, previousOwner, u.getFullName(), req.getComment());

                saveRecord(recordType, rec);
            }
            default -> throw new IllegalArgumentException("Unknown bulk action: " + req.getAction());
        }
    }

    private QmsRecord loadRecord(String recordType, Long id) {
        return switch (recordType) {
            case "CAPA"             -> capaRepo.findById(id).orElseThrow(() -> rowMissing(recordType, id));
            case "DEVIATION"        -> deviationRepo.findById(id).orElseThrow(() -> rowMissing(recordType, id));
            case "INCIDENT"         -> incidentRepo.findById(id).orElseThrow(() -> rowMissing(recordType, id));
            case "CHANGE_CONTROL"   -> changeControlRepo.findById(id).orElseThrow(() -> rowMissing(recordType, id));
            case "MARKET_COMPLAINT" -> marketComplaintRepo.findById(id).orElseThrow(() -> rowMissing(recordType, id));
            default                 -> throw new IllegalArgumentException("Record type not supported: " + recordType);
        };
    }

    private void saveRecord(String recordType, QmsRecord r) {
        switch (recordType) {
            case "CAPA"             -> capaRepo.save((Capa) r);
            case "DEVIATION"        -> deviationRepo.save((Deviation) r);
            case "INCIDENT"         -> incidentRepo.save((Incident) r);
            case "CHANGE_CONTROL"   -> changeControlRepo.save((com.qms.module.qms.changecontrol.entity.ChangeControl) r);
            case "MARKET_COMPLAINT" -> marketComplaintRepo.save((com.qms.module.qms.complaint.entity.MarketComplaint) r);
            default                 -> throw new IllegalArgumentException("Record type not supported: " + recordType);
        }
    }

    private static RuntimeException rowMissing(String t, Long id) {
        return new IllegalArgumentException(t + " " + id + " not found.");
    }
}
