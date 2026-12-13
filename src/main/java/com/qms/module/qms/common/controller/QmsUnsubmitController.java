package com.qms.module.qms.common.controller;

import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.changecontrol.entity.ChangeControl;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.workflow.QmsWorkflowEngine;
import com.qms.module.qms.complaint.entity.MarketComplaint;
import com.qms.module.qms.deviation.entity.Deviation;
import com.qms.module.qms.incident.entity.Incident;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Phase 4 Stage 6D — Un-submit (withdraw) endpoint shared by all 5 QMS
 * record types. Dispatches by recordType to the right JPA subclass via
 * {@link EntityManager#find} so we don't force a boilerplate pass
 * through every module's service bean.
 *
 * Guard rails are in {@link QmsWorkflowEngine#unsubmit} — this controller
 * is only the HTTP shell.
 */
@RestController
@RequestMapping("/api/v1/qms/{recordType}/{id}")
@RequiredArgsConstructor
@Tag(name = "QMS · Un-submit / withdraw")
@SecurityRequirement(name = "bearerAuth")
public class QmsUnsubmitController {

    private static final Map<String, Class<? extends QmsRecord>> SUBTYPES = Map.of(
            "CAPA",             Capa.class,
            "DEVIATION",        Deviation.class,
            "CHANGE_CONTROL",   ChangeControl.class,
            "INCIDENT",         Incident.class,
            "MARKET_COMPLAINT", MarketComplaint.class
    );

    @PersistenceContext
    private EntityManager em;

    private final QmsWorkflowEngine workflowEngine;

    @PostMapping("/unsubmit")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Withdraw a record from the first-reviewer stage back to DRAFT. "
                       + "Only the original raiser (or SUPER_ADMIN) may call; only valid for PENDING_REVIEW / PENDING_HOD.")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> unsubmit(
            @PathVariable String recordType,
            @PathVariable Long   id,
            @RequestBody  Map<String, Object> body) {

        Class<? extends QmsRecord> cls = SUBTYPES.get(
                recordType == null ? "" : recordType.toUpperCase());
        if (cls == null) throw AppException.badRequest("Unknown recordType: " + recordType);

        QmsRecord record = em.find(cls, id);
        if (record == null) throw AppException.notFound(recordType, id);
        if (Boolean.TRUE.equals(record.getIsDeleted())) {
            throw AppException.notFound(recordType, id);
        }

        String comment = body == null ? null : (String) body.get("comment");
        workflowEngine.unsubmit(record, comment);
        em.merge(record);

        return ApiResponse.ok("Record withdrawn", Map.of(
                "recordType",   recordType,
                "id",           id,
                "recordNumber", record.getRecordNumber() == null ? "" : record.getRecordNumber(),
                "status",       record.getStatus().name()));
    }
}
