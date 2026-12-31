package com.qms.module.qms.register;

import com.qms.common.exception.AppException;
import lombok.Getter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The seven quality registers: where an entry is stored and what its printout shows. All SQL here is constant. */
@Getter
public enum Register {

    OOS("Out-of-specification result", "Oos", "OOS_MANAGE", "qms_oos", "record_number", "title",
        "status NOT IN ('CLOSED','REJECTED','CANCELLED')", "due_date",
        fields("Status", "status", "Product", "product_name", "Batch", "batch_number", "Test", "test_name", "Method", "test_method",
               "Specification", "specification", "Observed result", "observed_result", "Sample", "sample_reference", "Analyst", "analyst_name",
               "LIMS reference", "lims_reference", "Raised by", "raised_by_name", "Raised on", "raised_date", "Due", "due_date", "Description", "description",
               "Phase IA, preliminary", "phase_ia_narrative", "Phase IB, laboratory", "phase_ib_narrative", "Phase II, full investigation", "phase_ii_narrative",
               "Phase III, retesting", "phase_iii_narrative", "Outcome", "oos_outcome", "Reason for the outcome", "outcome_justification", "Closed on", "closed_at"),
        List.of()),

    OOT("Trend limits", "OotRule", "OOT_RESULTS", "qms_oot_rule", "product_name", "test_name", "enabled", null,
        fields("Product", "product_name", "Test", "test_name", "Rule", "rule_kind", "Upper limit", "ucl", "Lower limit", "lcl", "Target", "target_value",
               "Window (days)", "window_days", "Notes", "notes"),
        List.of(new Part("Results", "SELECT observed_at AS \"Date\", batch_number AS \"Batch\", observed_value AS \"Result\", entered_by_name AS \"Entered by\", "
                    + "CASE WHEN signal_id IS NULL THEN '' ELSE 'Out of trend' END AS \"Signal\" FROM qms_oot_result WHERE rule_id = ? ORDER BY observed_at, id"),
                new Part("Signals", "SELECT observed_at AS \"Date\", batch_number AS \"Batch\", signal_kind AS \"Signal\", severity AS \"Severity\", narrative AS \"Answer\", "
                    + "acknowledged_by_name AS \"By\" FROM qms_oot_signal WHERE is_deleted = FALSE AND rule_id = ? ORDER BY observed_at"))),

    RISK("Risk assessment (FMEA)", "Risk", "RISK_MANAGE", "qms_risk", "risk_number", "title", "status <> 'CLOSED'", "next_review_date",
        fields("Status", "status", "Level", "risk_level", "Process or area", "process_area", "Product", "product_name", "Source", "risk_source", "Description", "description",
               "Severity (1-5)", "severity", "Occurrence (1-5)", "occurrence", "Detectability (1-5)", "detectability", "RPN", "rpn", "Owner", "owner_name", "Next review", "next_review_date"),
        List.of(new Part("Controls and measures", "SELECT kind AS \"Kind\", description AS \"Description\", owner_name AS \"Owner\", due_date AS \"Due\", completed_at AS \"Done\", "
                    + "post_severity AS \"S\", post_occurrence AS \"O\", post_detectability AS \"D\", post_rpn AS \"RPN after\" FROM qms_risk_control WHERE is_deleted = FALSE AND risk_id = ? ORDER BY id"),
                new Part("Reviews", "SELECT reviewed_at AS \"Date\", reviewed_by_name AS \"By\", outcome AS \"Result\", narrative AS \"What was reviewed\", next_review_date AS \"Next\" "
                    + "FROM qms_risk_review WHERE is_deleted = FALSE AND risk_id = ? ORDER BY reviewed_at"))),

    SUPPLIER("Supplier", "Supplier", "SUPPLIER_MANAGE", "qms_supplier", "supplier_code", "legal_name", "status NOT IN ('DISQUALIFIED')", "next_requal_date",
        fields("Status", "status", "Category", "category", "Criticality", "criticality", "Country", "country", "E-mail", "contact_email", "Phone", "contact_phone",
               "Qualify again every (months)", "requal_interval_months", "Next qualification", "next_requal_date", "Notes", "notes"),
        List.of(new Part("Qualifications", "SELECT assessed_at AS \"Date\", kind AS \"Kind\", outcome AS \"Outcome\", audit_score AS \"Score\", assessor_name AS \"By\", narrative AS \"Findings\", "
                    + "valid_until AS \"Valid until\" FROM qms_supplier_qualification WHERE is_deleted = FALSE AND supplier_id = ? ORDER BY assessed_at"))),

    RECALL("Product recall", "Recall", "RECALL_MANAGE", "qms_recall", "recall_number", "product_name", "status IN ('DRAFT','INITIATED','IN_PROGRESS')", null,
        fields("Status", "status", "Product", "product_name", "Class", "recall_class", "Scope", "scope", "Reason", "reason", "Started by", "initiated_by_name", "Started on", "initiated_at",
               "Finished on", "completed_at", "Closing summary", "closing_note"),
        List.of(new Part("Batches", "SELECT batch_number AS \"Batch\", manufactured_on AS \"Made\", expires_on AS \"Expires\", quantity_shipped AS \"Shipped\", quantity_in_market AS \"In market\", "
                    + "quantity_recovered AS \"Recovered\", disposition AS \"Decision\", notes AS \"Notes\" FROM qms_recall_batch WHERE is_deleted = FALSE AND recall_id = ? ORDER BY batch_number"),
                new Part("Notices", "SELECT sent_at AS \"Date\", kind AS \"To\", sent_to AS \"Name\", subject AS \"Subject\", body AS \"Text\", sent_by_name AS \"By\" "
                    + "FROM qms_recall_notice WHERE is_deleted = FALSE AND recall_id = ? ORDER BY sent_at"))),

    APR("Annual product review", "Apr", "APR_MANAGE", "qms_apr", "apr_number", "product_name", "status NOT IN ('CLOSED')", null,
        fields("Status", "status", "Product", "product_name", "From", "period_from", "To", "period_to", "Prepared by", "raised_by_name", "Records collected on", "generated_at",
               "Assessment", "narrative", "Decided by", "approved_by_name", "Decided on", "approved_at", "Closed on", "closed_at"),
        List.of()),

    EQUIPMENT("Equipment", "Equipment", "EQUIPMENT_MANAGE", "qms_equipment", "equipment_tag", "name", "status <> 'RETIRED'", "LEAST(next_calibration_on, next_pm_on)",
        fields("Status", "status", "Criticality", "criticality", "Manufacturer", "manufacturer", "Model", "model", "Serial number", "serial_no", "Location", "location", "Installed on", "installed_on",
               "Calibration every (months)", "calibration_interval_months", "Next calibration", "next_calibration_on", "Maintenance every (months)", "pm_interval_months",
               "Next maintenance", "next_pm_on", "Notes", "notes"),
        List.of(new Part("Activities", "SELECT performed_at AS \"Date\", kind AS \"Activity\", outcome AS \"Result\", performed_by_name AS \"By\", narrative AS \"Remarks\", report_ref AS \"Report\", "
                    + "next_due_on AS \"Next due\" FROM qms_equipment_event WHERE is_deleted = FALSE AND equipment_id = ? ORDER BY performed_at")));

    /** A table under the facts; its only parameter is the id of the entry. */
    public record Part(String title, String sql) {}

    private final String title, auditType, filePermission, table, numberColumn, nameColumn, openWhere, dueColumn;
    private final Map<String, String> facts;
    private final List<Part> parts;

    Register(String title, String auditType, String filePermission, String table, String numberColumn, String nameColumn, String openWhere, String dueColumn,
             Map<String, String> facts, List<Part> parts) {
        this.title = title; this.auditType = auditType; this.filePermission = filePermission; this.table = table;
        this.numberColumn = numberColumn; this.nameColumn = nameColumn; this.openWhere = openWhere; this.dueColumn = dueColumn;
        this.facts = facts; this.parts = parts;
    }

    static Register of(String key) {
        try { return valueOf(key.toUpperCase()); }
        catch (IllegalArgumentException e) { throw AppException.badRequest("Unknown register: " + key); }
    }

    private static Map<String, String> fields(String... labelThenColumn) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < labelThenColumn.length; i += 2) m.put(labelThenColumn[i], labelThenColumn[i + 1]);
        return m;
    }
}
