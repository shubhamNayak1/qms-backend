package com.qms.module.qms.common.workflow;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.qms.common.entity.QmsRecord;
import org.springframework.beans.BeanWrapperImpl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Fields a stage must have filled before the record can move forward out of
 * it. Checked by {@link QmsWorkflowEngine#transition} on forward moves only;
 * send-backs, rejections and cancellations are never blocked.
 *
 * Without this a CAPA could pass HOD Assessment with no corrective action,
 * preventive action or root cause, and be closed with no verification.
 * The frontend stage panels mirror the same lists so the button stays
 * disabled until the fields are filled.
 */
final class StageRequiredFields {

    private StageRequiredFields() {}

    private record Field(String property, String label) {}

    private static final Map<QmsRecordType, Map<QmsStatus, List<Field>>> RULES = Map.of(
        QmsRecordType.CAPA, Map.of(
            QmsStatus.PENDING_HOD, List.of(
                new Field("correctiveAction", "Initial Remedial Action"),
                new Field("preventiveAction", "Preventive Action"),
                new Field("rootCause", "Root Cause Analysis")),
            QmsStatus.PENDING_VERIFICATION, List.of(
                new Field("verificationActionTaken", "Action Taken / Documents Closed"),
                new Field("verificationEffectiveOn", "Effective / Implemented On")),
            QmsStatus.PENDING_VERIFICATION_REVIEW, List.of(
                new Field("verificationReviewComment", "QA Review of Verification"))),
        QmsRecordType.DEVIATION, Map.of(
            QmsStatus.PENDING_HOD, List.of(
                new Field("riskAssessment", "Risk Assessment"),
                new Field("impactAssessment", "Impact Assessment")),
            QmsStatus.PENDING_VERIFICATION, List.of(
                new Field("investigationSummary", "Investigation Summary"),
                new Field("verificationActionTaken", "Action Taken / Documents Closed"),
                new Field("verificationEffectiveOn", "Effective / Implemented On"))),
        QmsRecordType.INCIDENT, Map.of(
            QmsStatus.PENDING_HOD, List.of(
                new Field("investigationDetails", "Investigation Details")),
            QmsStatus.PENDING_VERIFICATION, List.of(
                new Field("verificationNarrative", "Verification"),
                new Field("verificationActionTaken", "Action Taken / Documents Closed"),
                new Field("verificationEffectiveOn", "Effective / Implemented On"))),
        QmsRecordType.MARKET_COMPLAINT, Map.of(
            QmsStatus.PENDING_INVESTIGATION, List.of(
                new Field("impactAssessment", "Impact Assessment"),
                new Field("investigationFindings", "Investigation Findings")),
            QmsStatus.PENDING_HEAD_QA, List.of(
                new Field("customerResponse", "Customer Response"),
                new Field("resolutionDetails", "Resolution Details")))
    );

    /** Statuses a move into which is never a "forward" move. */
    private static boolean isBackwardOrStop(QmsStatus target) {
        return target == QmsStatus.DRAFT || target == QmsStatus.REJECTED
            || target == QmsStatus.CANCELLED || target == QmsStatus.PENDING_DEPT_COMMENT;
    }

    static void check(QmsRecord record, QmsStatus from, QmsStatus to, boolean isReturn) {
        if (isReturn || isBackwardOrStop(to)) return;
        List<Field> fields = RULES.getOrDefault(record.getRecordType(), Map.of()).get(from);
        if (fields == null || fields.isEmpty()) return;

        BeanWrapperImpl bean = new BeanWrapperImpl(record);
        List<String> missing = new ArrayList<>();
        for (Field f : fields) {
            if (!bean.isReadableProperty(f.property())) continue;
            if (isBlank(bean.getPropertyValue(f.property()))) missing.add(f.label());
        }
        if (!missing.isEmpty()) {
            throw AppException.badRequest("Fill in " + String.join(", ", missing)
                    + " before forwarding this record.");
        }
    }

    /** Fields an admin made required. Skipped when the switch a field belongs to is off. */
    static void checkExtra(QmsRecord record, List<com.qms.module.admin.workflow.service.WorkflowDesignerService.StageField> fields,
                           QmsStatus to, boolean isReturn) {
        // Unlike check(), going on to department comments counts as forward: the record does not come back here.
        if (isReturn || to == QmsStatus.DRAFT || to == QmsStatus.REJECTED || to == QmsStatus.CANCELLED) return;
        BeanWrapperImpl bean = new BeanWrapperImpl(record);
        List<String> missing = fields.stream()
                .filter(f -> f.dependsOn() == null || Boolean.TRUE.equals(bean.getPropertyValue(f.dependsOn())))
                .filter(f -> isBlank(bean.getPropertyValue(f.key())))
                .map(f -> f.label()).toList();
        if (!missing.isEmpty()) {
            throw AppException.badRequest("Fill in " + String.join(", ", missing)
                    + " before forwarding this record.");
        }
    }

    private static boolean isBlank(Object v) {
        if (v == null) return true;
        if (v instanceof String s) {
            String text = s.replaceAll("<[^>]*>", "").replace("&nbsp;", " ").trim();
            return text.isEmpty();
        }
        return false;
    }
}
