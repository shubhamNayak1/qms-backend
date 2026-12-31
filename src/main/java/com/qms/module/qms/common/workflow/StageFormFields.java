package com.qms.module.qms.common.workflow;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;

import java.util.*;

import static com.qms.common.enums.QmsStatus.*;

/**
 * The form fields each workflow step shows, per module. Keep in step with the
 * STAGE_DESCRIPTORS of the record screens (CapaStagePanel.js and the others).
 *
 * MANDATORY fields cannot be changed by an admin. SWITCH fields are yes/no:
 * they can be hidden, but "required" has no meaning for them.
 */
public final class StageFormFields {

    private StageFormFields() {}

    public enum Kind { MANDATORY, OPTIONAL, SWITCH, FIXED }

    /** @param dependsOn the switch that must be on for this field to be shown, or null */
    public record FormField(String key, String label, Kind kind, String dependsOn) {
        public boolean locked() { return kind == Kind.MANDATORY || kind == Kind.FIXED; }
    }

    private static FormField must(String key, String label)     { return new FormField(key, label, Kind.MANDATORY, null); }
    private static FormField optional(String key, String label) { return new FormField(key, label, Kind.OPTIONAL, null); }
    private static FormField toggle(String key, String label)   { return new FormField(key, label, Kind.SWITCH, null); }
    /** Shown as information only: this form is not driven by the workflow settings. */
    private static FormField fixed(String key, String label)    { return new FormField(key, label, Kind.FIXED, null); }
    private static FormField when(String toggle, String key, String label) {
        return new FormField(key, label, Kind.OPTIONAL, toggle);
    }
    private static FormField mustWhen(String toggle, String key, String label) {
        return new FormField(key, label, Kind.MANDATORY, toggle);
    }

    private static final Map<QmsRecordType, Map<QmsStatus, List<FormField>>> FORMS = Map.of(
        QmsRecordType.CAPA, Map.of(
            DRAFT, List.of(must("title", "Title"), fixed("priority", "Priority"), fixed("capaType", "CAPA Type"),
                fixed("source", "Source"),
                fixed("referenceDocumentNo", "Reference Document No."), fixed("productName", "Product Name"), fixed("batchNumber", "Batch Number"),
                fixed("description", "Description")),
            PENDING_HOD, List.of(
                must("correctiveAction", "Initial Remedial Action"),
                must("preventiveAction", "Preventive Action"),
                must("rootCause", "Root Cause Analysis"),
                optional("rootCauseCategoryCodes", "Root-cause categories")),
            PENDING_QA_REVIEW, List.of(toggle("siteHeadRequired", "Site Head Required")),
            PENDING_SITE_HEAD, List.of(optional("comments", "Comments / Concurrence")),
            PENDING_VERIFICATION, List.of(
                must("verificationActionTaken", "Action Taken / Documents Closed"),
                must("verificationEffectiveOn", "Effective / Implemented On"),
                optional("verificationOtherComments", "Other Comments")),
            PENDING_VERIFICATION_REVIEW, List.of(
                must("verificationReviewComment", "QA Review of Verification"),
                toggle("qrmRequired", "QRM Required"),
                optional("qrmReference", "QRM Reference"),
                optional("qrmOutcome", "QRM Outcome"))),
        QmsRecordType.DEVIATION, Map.of(
            DRAFT, List.of(must("title", "Title"), fixed("priority", "Priority"), fixed("deviationType", "Deviation Type"),
                fixed("productBatch", "Product / Batch"), fixed("batchNumber", "Batch No."), fixed("arNumber", "AR No."),
                fixed("equipmentNo", "Equipment No."), fixed("documentNo", "Document / SOP No."), fixed("processArea", "Process Area"),
                fixed("parentIncidentId", "Parent Incident"), fixed("shift", "Shift"), fixed("modeOfIntimation", "Mode of Intimation"), fixed("observationDate", "Observation Date / Time"),
                fixed("dueDate", "Due Date"), fixed("qualitySystemCode", "Impact — Quality System"), fixed("impactSubtypeCode", "Impact Subtype"), fixed("category", "Category (severity)"),
                fixed("description", "Description")),
            PENDING_HOD, List.of(
                must("riskAssessment", "Risk Assessment"),
                must("impactAssessment", "Impact Assessment"),
                optional("investigationRequired", "Investigation required"),
                toggle("capaRequired", "CAPA Required"),
                when("capaRequired", "linkedCapaNumber", "Linked CAPA #")),
            PENDING_QA_REVIEW, List.of(
                toggle("siteHeadRequired", "Site Head Required"),
                toggle("customerCommentRequired", "Customer Comment Required")),
            PENDING_RA_REVIEW, List.of(
                toggle("regulatorySubmissionRequired", "Regulatory Submission Required"),
                when("regulatorySubmissionRequired", "regulatorySubmissionReference", "Submission Reference"),
                optional("comments", "Comments / Concurrence")),
            PENDING_CUSTOMER_COMMENT, List.of(
                optional("customerRepresentative", "Customer Representative"),
                optional("customerComment", "Customer Response / Feedback")),
            // No Site Head form: their remark is stored with the signature; "comments" holds the RA's.
            PENDING_VERIFICATION, List.of(
                optional("investigationPhase", "Investigation phase"),
                optional("investigationTechniqueCode", "Investigation technique"),
                optional("impactedBatches", "Impacted batches"),
                must("investigationSummary", "Investigation Summary"),
                must("verificationActionTaken", "Action Taken / Documents Closed"),
                must("verificationEffectiveOn", "Effective / Implemented On"),
                optional("verificationOtherComments", "Other Comments"))),
        QmsRecordType.INCIDENT, Map.of(
            DRAFT, List.of(must("title", "Title"), fixed("priority", "Priority"), fixed("incidentSubType", "Sub-Type"),
                fixed("incidentType", "Incident Type"), fixed("severity", "Severity"), fixed("location", "Location"),
                fixed("occurrenceDate", "Occurrence Date"), fixed("reportedBy", "Reported By"), fixed("immediateAction", "Immediate Action Taken"),
                fixed("description", "Description")),
            PENDING_HOD, List.of(
                optional("incidentSubType", "Sub-Type"),
                optional("severity", "Severity"),
                toggle("retestingRequired", "Retesting Required"),
                toggle("deviationRequired", "Deviation Required"),
                must("investigationDetails", "Investigation Details"),
                optional("riskAssessment", "Risk Assessment"),
                toggle("capaRequired", "CAPA Required"),
                when("capaRequired", "linkedCapaNumber", "Linked CAPA #")),
            PENDING_QA_REVIEW, List.of(
                toggle("siteHeadRequired", "Site Head Required"),
                optional("abnormalityRemedialAction", "Abnormality in Proposed Remedial Action")),
            PENDING_SITE_HEAD, List.of(optional("comments", "Comments / Concurrence")),
            PENDING_VERIFICATION, List.of(must("verificationNarrative", "Verification Narrative"),
                must("verificationActionTaken", "Action Taken / Documents Closed"),
                must("verificationEffectiveOn", "Effective / Implemented On"),
                optional("verificationOtherComments", "Other Comments"))),
        QmsRecordType.MARKET_COMPLAINT, Map.of(
            DRAFT, List.of(must("title", "Title"), fixed("priority", "Priority"), fixed("customerName", "Customer Name"),
                fixed("productName", "Product / Material"), fixed("batchNumber", "Batch Number"),
                fixed("receivedDate", "Received Date"), fixed("customerCountry", "Country"),
                fixed("description", "Complaint Description")),
            PENDING_INVESTIGATION, List.of(
                must("impactAssessment", "Impact Assessment"),
                must("investigationFindings", "Investigation Findings"),
                toggle("capaRequired", "CAPA Required"),
                when("capaRequired", "capaReference", "Linked CAPA #")),
            PENDING_HEAD_QA, List.of(
                must("customerResponse", "Customer Response / Feedback"),
                optional("customerSatisfied", "Customer Satisfied?"),
                must("resolutionDetails", "Resolution Details"))),
        QmsRecordType.CHANGE_CONTROL, Map.of(
            DRAFT, List.of(must("title", "Title"), fixed("changeType", "Change Type"),
                fixed("productMaterial", "Product / Material"),
                fixed("ccSubtypeCode", "Quality System Subtype"), fixed("applicableMarkets", "Applicable Markets"),
                fixed("changeReason", "Reason for Change")),
            PENDING_HOD, List.of(
                toggle("impactOnQualification", "Impact on Qualification"),
                toggle("impactOnDocumentation", "Impact on Documentation"),
                toggle("impactOnValidation", "Impact on Validation"),
                toggle("impactOnMaterialSource", "Impact on Material Source"),
                toggle("impactRegulatoryAspects", "Regulatory Aspects"),
                toggle("impactOnArtworkPack", "Impact on Artwork / Pack"),
                toggle("impactOther", "Any Other"),
                mustWhen("impactOther", "impactOtherComment", "Any Other: comment"),
                toggle("initialRiskAssessmentRequired", "Initial Risk Assessment Required"),
                mustWhen("initialRiskAssessmentRequired", "initialRiskAssessment", "Initial Risk Assessment"),
                must("initialAssessment", "Initial Assessment")),
            // Filled in two parts, before and after the departments comment, so it is not adjustable.
            PENDING_QA_REVIEW, List.of(
                must("category", "Risk Level"), must("preRemark", "Pre-Remark"),
                must("comments", "Post Remark / Justification"),
                fixed("qaEvaluationRemark", "QA Evaluation Remark"),
                fixed("riskAssessmentRequired", "Risk Assessment"),
                fixed("riskAssessment", "Risk Assessment Narrative"),
                fixed("siteHeadRequired", "Site Head Required"),
                fixed("customerCommunicationRequired", "Customer Communication Required")),
            PENDING_RA_REVIEW, List.of(
                toggle("regulatorySubmissionRequired", "Regulatory Assessment Required"),
                when("regulatorySubmissionRequired", "regulatorySubmissionReference", "Submission Reference / Dossier"),
                when("regulatorySubmissionRequired", "regulatorySubmissionCountry", "Any Specify Country")),
            // No Site Head form: their remark is stored with the signature; "comments" holds QA's post remark.
            PENDING_CUSTOMER_COMMENT, List.of(
                must("customerRepresentative", "Customer Representative"),
                must("customerComment", "Customer Comments")),
            PENDING_VERIFICATION, List.of(
                must("verificationActionTaken", "Action Taken / Documents Closed"),
                must("verificationEffectiveOn", "Effective / Implemented On"),
                optional("verificationOtherComments", "Other Comments"),
                optional("verificationRegCommunication", "Communication to Reg. Department"))));

    public static List<FormField> of(QmsRecordType type, QmsStatus status) {
        return FORMS.getOrDefault(type, Map.of()).getOrDefault(status, List.of());
    }

    public static Set<QmsStatus> statuses(QmsRecordType type) {
        return FORMS.getOrDefault(type, Map.of()).keySet();
    }
}
