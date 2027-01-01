package com.qms.module.qms.common.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.qms.common.util.HtmlSanitizer;
import com.qms.module.qms.common.dto.request.QmsBaseRequest;
import com.qms.module.qms.common.dto.response.QmsBaseResponse;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.workflow.StatusHistoryEntry;
import com.qms.module.qms.common.workflow.WorkflowRuleResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Reusable mapping helper shared by all QMS sub-module services.
 * Sub-module services call these methods to avoid duplicating
 * the same field-mapping code in every mapper class.
 */
@Component
@RequiredArgsConstructor
public class QmsRecordMapper {

    // Phase 4 Stage 2 — same resolver the engine uses, so the UI's
    // "Allowed next statuses" and the engine's own validation stay in
    // lockstep when an admin-authored workflow is active.
    private final WorkflowRuleResolver workflowRules;
    private final com.qms.module.user.service.SignerNames names;

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule());
    private static final TypeReference<List<StatusHistoryEntry>> HISTORY_TYPE =
            new TypeReference<>() {};

    /**
     * Copy all shared QmsBaseRequest fields onto a QmsRecord entity.
     *
     * Rich-text fields are run through {@link HtmlSanitizer} on their
     * way in so no client HTML — including inline event handlers,
     * javascript: links, or style payloads outside the allowlist — ever
     * lands in the DB. See docs/permissions.md § compliance context
     * and R.4 commit for the full allowlist.
     */
    public void applyRequest(QmsBaseRequest req, QmsRecord record) {
        if (req.getTitle()                       != null) record.setTitle(req.getTitle());
        if (req.getDescription()                 != null) record.setDescription(HtmlSanitizer.sanitize(req.getDescription()));
        if (req.getPriority()                    != null) record.setPriority(req.getPriority());
        if (req.getAssignedToId()                != null) record.setAssignedToId(req.getAssignedToId());
        if (req.getDepartment()                  != null) record.setDepartment(req.getDepartment());
        if (req.getDepartmentId()                != null) record.setDepartmentId(req.getDepartmentId());
        if (req.getDueDate()                     != null) record.setDueDate(req.getDueDate());
        if (req.getTargetCompletionDate()        != null) record.setTargetCompletionDate(req.getTargetCompletionDate());
        if (req.getRootCause()                   != null) record.setRootCause(HtmlSanitizer.sanitize(req.getRootCause()));
        if (req.getCorrectiveAction()            != null) record.setCorrectiveAction(HtmlSanitizer.sanitize(req.getCorrectiveAction()));
        if (req.getComments()                    != null) record.setComments(HtmlSanitizer.sanitize(req.getComments()));
        // Shared common fields lifted to QmsRecord (V19) — let HOD review,
        // RA evaluation, customer comment, verification stages all update
        // their dedicated fields via the per-module PUT endpoint.
        if (req.getInitialAssessment()           != null) record.setInitialAssessment(HtmlSanitizer.sanitize(req.getInitialAssessment()));
        if (req.getRiskAssessment()              != null) record.setRiskAssessment(HtmlSanitizer.sanitize(req.getRiskAssessment()));
        if (req.getCategory()                    != null) record.setCategory(req.getCategory());
        if (req.getCustomerCommunicationRequired() != null)
            record.setCustomerCommunicationRequired(req.getCustomerCommunicationRequired());
        if (req.getCustomerRepresentative()      != null) record.setCustomerRepresentative(req.getCustomerRepresentative());
        if (req.getCustomerComment()             != null) record.setCustomerComment(HtmlSanitizer.sanitize(req.getCustomerComment()));
        if (req.getVerificationActionTaken()       != null) record.setVerificationActionTaken(HtmlSanitizer.sanitize(req.getVerificationActionTaken()));
        if (req.getVerificationEffectiveOn()       != null) record.setVerificationEffectiveOn(req.getVerificationEffectiveOn());
        if (req.getVerificationDocumentsReissue()  != null) record.setVerificationDocumentsReissue(req.getVerificationDocumentsReissue());
        if (req.getVerificationOtherComments()     != null) record.setVerificationOtherComments(HtmlSanitizer.sanitize(req.getVerificationOtherComments()));
        if (req.getVerificationRegCommunication()  != null) record.setVerificationRegCommunication(HtmlSanitizer.sanitize(req.getVerificationRegCommunication()));
    }

    /** Copy all shared QmsRecord fields into a QmsBaseResponse DTO. */
    public void applyResponse(QmsRecord record, QmsBaseResponse response) {
        response.setId(record.getId());
        response.setRecordNumber(record.getRecordNumber());
        response.setRecordType(record.getRecordType());
        response.setTitle(record.getTitle());
        response.setDescription(record.getDescription());
        response.setStatus(record.getStatus());
        response.setPriority(record.getPriority());
        response.setAssignedToId(record.getAssignedToId());
        response.setAssignedToName(record.getAssignedToName());
        response.setRaisedById(record.getRaisedById());
        response.setRaisedByName(record.getRaisedByName());
        response.setDepartment(record.getDepartment());
        response.setDepartmentId(record.getDepartmentId());
        response.setCommentingDepartmentId(record.getCommentingDepartmentId());
        response.setDueDate(record.getDueDate());
        response.setClosedDate(record.getClosedDate());
        response.setTargetCompletionDate(record.getTargetCompletionDate());
        response.setApprovedById(record.getApprovedById());
        response.setApprovedByName(record.getApprovedByName());
        response.setApprovedAt(record.getApprovedAt());
        response.setApprovalComments(record.getApprovalComments());
        response.setRootCause(record.getRootCause());
        response.setCorrectiveAction(record.getCorrectiveAction());
        response.setComments(record.getComments());
        // Shared common fields lifted to QmsRecord (V19)
        response.setInitialAssessment(record.getInitialAssessment());
        response.setRiskAssessment(record.getRiskAssessment());
        response.setCategory(record.getCategory());
        response.setCustomerCommunicationRequired(record.getCustomerCommunicationRequired());
        response.setCustomerRepresentative(record.getCustomerRepresentative());
        response.setCustomerComment(record.getCustomerComment());
        response.setVerificationActionTaken(record.getVerificationActionTaken());
        response.setVerificationEffectiveOn(record.getVerificationEffectiveOn());
        response.setVerificationDocumentsReissue(record.getVerificationDocumentsReissue());
        response.setVerificationOtherComments(record.getVerificationOtherComments());
        response.setVerificationRegCommunication(record.getVerificationRegCommunication());
        response.setTargetDateExtensionDate(record.getTargetDateExtensionDate());
        response.setTargetDateExtensionReason(record.getTargetDateExtensionReason());
        response.setTargetDateExtensionStatus(record.getTargetDateExtensionStatus());
        response.setTargetDateExtensionRequestedById(record.getTargetDateExtensionRequestedById());
        response.setTargetDateExtensionRequestedAt(record.getTargetDateExtensionRequestedAt());
        response.setTargetDateExtensionDecidedById(record.getTargetDateExtensionDecidedById());
        response.setTargetDateExtensionDecidedAt(record.getTargetDateExtensionDecidedAt());
        response.setOverdue(record.isOverdue());
        response.setAllowedTransitions(workflowRules.allowedFrom(record.getRecordType(), record.getStatus()));
        response.setResendCount(record.getResendCount());
        response.setStatusHistory(deserializeHistory(record.getStatusHistory()));
        response.setCreatedAt(record.getCreatedAt());
        response.setUpdatedAt(record.getUpdatedAt());
        response.setCreatedBy(record.getCreatedBy());
        response.setUpdatedBy(record.getUpdatedBy());
        response.setDisabled(Boolean.TRUE.equals(record.getIsDeleted()));
    }

    private List<StatusHistoryEntry> deserializeHistory(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<StatusHistoryEntry> list = MAPPER.readValue(json, HISTORY_TYPE);
            list.forEach(h -> h.setChangedByName(names.fullName(h.getChangedByUsername())));
            return list;
        }
        catch (Exception e) { return List.of(); }
    }
}
