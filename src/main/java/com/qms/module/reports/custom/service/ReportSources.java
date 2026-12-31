package com.qms.module.reports.custom.service;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.product.Products;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * The data a custom report can be built from. Each source is a fixed SQL
 * sub-select whose output columns are the only names a spec may use (the
 * allow-list), plus an access rule that decides whether the caller may use
 * the source at all and which rows they may see.
 *
 * Everything here is a constant string written in this file; values from a
 * spec are only ever bound as JDBC parameters (see CustomReportCompiler).
 * Hidden helper columns used by the row rules start with "_" and can never
 * be selected, filtered or sorted on.
 */
@Component
@RequiredArgsConstructor
public class ReportSources {

    public enum Type { TEXT, DATE, NUMBER }

    /** A selectable column. {@code pick}: offer its distinct values as quick-filter choices. */
    public record Col(String key, String label, Type type, boolean pick) {}

    /** Row rule for the current caller: extra WHERE (on the sub-select's aliases) + its parameters. */
    public record Scope(String where, List<Object> params) {
        static Scope all() { return new Scope(null, List.of()); }
    }

    public record Source(String key, String label, String area, String description, String sql,
                         LinkedHashMap<String, Col> columns, List<String> defaultColumns, String defaultSort) {}

    /** Who is asking, resolved once per request. */
    public record Caller(Long userId, Set<String> authorities, boolean superAdmin, boolean qaHead,
                         DocumentAccessService.Viewer docViewer, Set<String> hodDepartments) {
        boolean has(String... names) {
            for (String n : names) if (authorities.contains(n)) return true;
            return false;
        }
        boolean admin() { return superAdmin || has("ROLE_ADMIN", "SYSTEM_OVERRIDE"); }
    }

    private final OrgSecurityService orgSecurity;
    private final DocumentAccessService documentAccess;
    private final JdbcTemplate jdbc;
    private final Products products;
    private final QmsAccess qmsAccess;

    // ── Source catalogue ──────────────────────────────────────────────────
    private static final Map<String, Source> SOURCES = new LinkedHashMap<>();

    private static LinkedHashMap<String, Col> cols(Col... cs) {
        LinkedHashMap<String, Col> m = new LinkedHashMap<>();
        for (Col c : cs) m.put(c.key(), c);
        return m;
    }
    private static Col t(String k, String l) { return new Col(k, l, Type.TEXT, false); }
    private static Col p(String k, String l) { return new Col(k, l, Type.TEXT, true); }
    private static Col d(String k, String l) { return new Col(k, l, Type.DATE, false); }
    private static Col n(String k, String l) { return new Col(k, l, Type.NUMBER, false); }

    /** The columns every log of quality records has, after the record's own ones. */
    private static LinkedHashMap<String, Col> logCols(Col... own) {
        LinkedHashMap<String, Col> m = cols(t("record_number", "Record number"), d("created_at", "Raised on"), t("title", "Title"), t("description", "Description"), p("category", "Category"));
        m.putAll(cols(own));
        m.putAll(cols(p("status", "Status"), p("department", "Department"), t("raised_by_name", "Raised by"), d("approved_at", "Approved on"), t("approved_by_name", "Approved by"),
                d("target_date", "Target date"), d("extended_to", "Extended to"), n("extended_days", "Extended by (days)"), t("extension_reason", "Reason for extension"),
                n("actions", "Action plans"), n("open_actions", "Open action plans"), p("overdue", "Overdue"), d("closed_date", "Closed on"), n("days_to_close", "Days to close")));
        return m;
    }

    private static void add(Source s) { SOURCES.put(s.key(), s); }

    static {
        // QMS records (the original custom-report source).
        add(new Source("QMS", "Quality records", "Quality",
                "CAPA, deviations, incidents, market complaints and change controls.",
                "SELECT * FROM bi_qms_records",
                cols(p("record_type", "Record type"), t("record_number", "Record number"), t("title", "Title"),
                     p("status", "Status"), p("priority", "Priority"), p("department", "Department"),
                     n("department_id", "Department ID"), n("assigned_to_id", "Assignee ID"),
                     t("assigned_to_name", "Assigned to"), n("raised_by_id", "Raised-by ID"),
                     t("raised_by_name", "Raised by"), n("site_id", "Site ID"),
                     d("created_at", "Raised on"), d("closed_date", "Closed on"), n("days_open", "Days open")),
                List.of("record_number", "title", "record_type", "status", "priority", "department", "assigned_to_name", "created_at"),
                "created_at"));

        // The logs an inspector asks for: one row per record, action plan or extension, with every date.
        String plain = "TRIM(REGEXP_REPLACE(REGEXP_REPLACE(COALESCE(r.description, ''), '<[^>]+>', ' ', 'g'), '\\s+', ' ', 'g'))";
        String log = "SELECT '%s' AS _type, r.department_id AS _department_id, r.raised_by_id AS _raised_by_id, r.assigned_to_id AS _assigned_to_id, "
                + "r.record_number, r.created_at, r.title, " + plain + """
                 AS description, INITCAP(REPLACE(r.status, '_', ' ')) AS status, r.category, r.department, r.raised_by_name,
                  ap.approved_at, ap.approved_by_name, COALESCE(x.first_target, r.target_completion_date) AS target_date, x.extended_to, x.extended_to - x.first_target AS extended_days,
                  x.reasons AS extension_reason, a.actions, a.open_actions, r.closed_date, r.closed_date - CAST(r.created_at AS date) AS days_to_close,
                  CASE WHEN r.closed_date IS NULL AND r.status <> 'CANCELLED' AND r.target_completion_date < CURRENT_DATE THEN 'Yes' ELSE 'No' END AS overdue%s
                  FROM %s r
                  LEFT JOIN LATERAL (SELECT (ARRAY_AGG(h.previous_target_date ORDER BY h.id))[1] AS first_target, (ARRAY_AGG(h.requested_date ORDER BY h.id DESC))[1] AS extended_to,
                                            STRING_AGG(h.reason_text, '; ' ORDER BY h.id) AS reasons
                                       FROM qms_tcd_extension_history h WHERE h.record_type = '%s' AND h.record_id = r.id AND h.status = 'APPROVED' AND NOT h.is_deleted) x ON TRUE
                  LEFT JOIN LATERAL (SELECT COUNT(*) AS actions, COUNT(*) FILTER (WHERE i.status <> 'COMPLETED') AS open_actions
                                       FROM qms_department_action_items i JOIN qms_department_comments c ON c.id = i.dept_comment_id
                                      WHERE c.record_type = '%s' AND c.record_id = r.id AND NOT i.is_deleted AND NOT c.is_deleted) a ON TRUE
                  LEFT JOIN LATERAL (SELECT CAST(e->>'changedAt' AS timestamp) AS approved_at, COALESCE(NULLIF(TRIM(CONCAT(u.first_name, ' ', u.last_name)), ''), e->>'changedByUsername') AS approved_by_name
                                       FROM JSONB_ARRAY_ELEMENTS(CASE WHEN LEFT(r.status_history, 1) = '[' THEN CAST(r.status_history AS jsonb) ELSE CAST('[]' AS jsonb) END) e
                                       LEFT JOIN users u ON u.username = e->>'changedByUsername'
                                      WHERE e->>'fromStatus' = 'PENDING_HEAD_QA' AND e->>'toStatus' IN ('PENDING_ATTACHMENTS', 'PENDING_CLOSURE', 'PENDING_VERIFICATION', 'CLOSED')
                                      ORDER BY 1 DESC LIMIT 1) ap ON TRUE
                 WHERE NOT r.is_deleted""";
        Col[] own = {p("source", "Source of CAPA"), p("capa_type", "Type"), t("parent_record_number", "Raised from"), t("root_cause", "Root cause"), p("is_effective", "Effective")};
        add(new Source("QMS_CAPA_LOG", "CAPA log", "Quality", "Every CAPA with its source, approval, target date, extension and action plans.",
                log.formatted("CAPA", ", r.source, r.capa_type, r.parent_record_number, r.root_cause, CASE WHEN r.is_effective THEN 'Yes' WHEN NOT r.is_effective THEN 'No' END AS is_effective", "qms_capa", "CAPA", "CAPA"),
                logCols(own), List.of("record_number", "created_at", "description", "source", "status", "approved_at", "target_date", "extended_to", "closed_date"), "created_at"));
        add(new Source("QMS_CHANGE_LOG", "Change control log", "Quality", "Every change control with its category, what it relates to, approval, target date and extension.",
                log.formatted("CHANGE_CONTROL", ", r.change_type, r.change_category, r.risk_level, r.implementation_date", "qms_change_control", "CHANGE_CONTROL", "CHANGE_CONTROL"),
                logCols(p("change_type", "Change related to"), p("change_category", "Permanent or temporary"), p("risk_level", "Risk level"), d("implementation_date", "Carried out on")),
                List.of("record_number", "created_at", "title", "category", "change_type", "status", "approved_at", "target_date", "extended_to", "closed_date"), "created_at"));
        add(new Source("QMS_DEVIATION_LOG", "Deviation log", "Quality", "Every deviation with its classification, investigation, target date and extension.",
                log.formatted("DEVIATION", ", r.deviation_type, r.process_area, r.product_batch, r.observation_date, r.linked_capa_number, (SELECT i.lead_name FROM qms_investigation i WHERE i.record_type = 'DEVIATION' AND i.record_id = r.id) AS investigated_by, "
                        + "(SELECT i.root_cause FROM qms_investigation i WHERE i.record_type = 'DEVIATION' AND i.record_id = r.id) AS root_cause", "qms_deviation", "DEVIATION", "DEVIATION"),
                logCols(p("deviation_type", "Type"), p("process_area", "Process or area"), t("product_batch", "Product or batch"), d("observation_date", "Observed on"),
                        t("linked_capa_number", "CAPA"), t("investigated_by", "Investigation led by"), t("root_cause", "Root cause")),
                List.of("record_number", "created_at", "title", "category", "department", "status", "target_date", "extended_to", "closed_date"), "created_at"));

        String records = """
                (SELECT 'CAPA' AS type, id, record_number, title, department_id, raised_by_id, assigned_to_id, status FROM qms_capa WHERE NOT is_deleted
                 UNION ALL SELECT 'DEVIATION', id, record_number, title, department_id, raised_by_id, assigned_to_id, status FROM qms_deviation WHERE NOT is_deleted
                 UNION ALL SELECT 'INCIDENT', id, record_number, title, department_id, raised_by_id, assigned_to_id, status FROM qms_incident WHERE NOT is_deleted
                 UNION ALL SELECT 'MARKET_COMPLAINT', id, record_number, title, department_id, raised_by_id, assigned_to_id, status FROM qms_market_complaint WHERE NOT is_deleted
                 UNION ALL SELECT 'CHANGE_CONTROL', id, record_number, title, department_id, raised_by_id, assigned_to_id, status FROM qms_change_control WHERE NOT is_deleted) r""";
        String rowRule = "SELECT r.type AS _type, r.department_id AS _department_id, r.raised_by_id AS _raised_by_id, r.assigned_to_id AS _assigned_to_id, "
                + "CASE r.type WHEN 'CAPA' THEN 'CAPA' ELSE INITCAP(REPLACE(r.type, '_', ' ')) END AS record_type, r.record_number, r.title, INITCAP(REPLACE(r.status, '_', ' ')) AS record_status, ";
        add(new Source("QMS_ACTIONS", "Action plan log", "Quality", "Every action plan: what, who, by when, extended how often, and what was done.",
                rowRule + """
                'AI-' || LPAD(CAST(i.id AS varchar), 6, '0') AS action_number, i.description, c.department_name AS department, CASE WHEN i.mandatory THEN 'Yes' ELSE 'No' END AS mandatory,
                  INITCAP(REPLACE(i.status, '_', ' ')) AS status, i.created_at, i.target_date, i.extension_date, i.extension_date - i.target_date AS extended_days,
                  (SELECT COUNT(*) FROM qms_action_item_extension e WHERE e.action_item_id = i.id) AS extensions, i.extension_reason, i.action_taken, i.completed_by_name, i.completed_at,
                  CASE WHEN i.status <> 'COMPLETED' AND COALESCE(i.extension_date, i.target_date) < CURRENT_DATE THEN 'Yes' ELSE 'No' END AS overdue
                  FROM qms_department_action_items i JOIN qms_department_comments c ON c.id = i.dept_comment_id
                  JOIN """ + " " + records + " ON r.type = c.record_type AND r.id = c.record_id WHERE NOT i.is_deleted AND NOT c.is_deleted",
                cols(t("action_number", "Action number"), p("record_type", "Record type"), t("record_number", "Record number"), t("title", "Record title"), p("record_status", "Record status"),
                     t("description", "Action"), p("department", "Department"), p("mandatory", "Mandatory"), p("status", "Status"), d("created_at", "Assigned on"), d("target_date", "Target date"),
                     d("extension_date", "Extended to"), n("extended_days", "Extended by (days)"), n("extensions", "Extensions"), t("extension_reason", "Reason for extension"), t("action_taken", "Action taken"),
                     t("completed_by_name", "Completed by"), d("completed_at", "Completed on"), p("overdue", "Overdue")),
                List.of("action_number", "record_number", "description", "department", "status", "target_date", "extension_date", "action_taken", "completed_at"), "created_at"));
        add(new Source("QMS_EXTENSIONS", "Extension log", "Quality", "Every extension of a target date, for records and for action plans.",
                rowRule + """
                CAST('Record' AS varchar) AS extension_of, h.previous_target_date AS previous_date, h.requested_date AS new_date, h.requested_date - h.previous_target_date AS extended_days,
                  INITCAP(REPLACE(h.reason_code, '_', ' ')) AS reason_group, h.reason_text AS reason, INITCAP(h.status) AS status, h.approval_level AS extension_no,
                  TRIM(CONCAT(q.first_name, ' ', q.last_name)) AS asked_by, h.requested_at AS asked_at, TRIM(CONCAT(z.first_name, ' ', z.last_name)) AS decided_by, h.decided_at, h.decision_remark
                  FROM qms_tcd_extension_history h LEFT JOIN users q ON q.id = h.requested_by_id LEFT JOIN users z ON z.id = h.decided_by_id
                  JOIN """ + " " + records + " ON r.type = h.record_type AND r.id = h.record_id WHERE NOT h.is_deleted UNION ALL " + rowRule + """
                'Action plan AI-' || LPAD(CAST(i.id AS varchar), 6, '0'), e.previous_date, e.new_date, e.new_date - e.previous_date, NULL, e.reason, 'Recorded',
                  ROW_NUMBER() OVER (PARTITION BY i.id ORDER BY e.id), e.extended_by, e.extended_at, NULL, NULL, NULL
                  FROM qms_action_item_extension e JOIN qms_department_action_items i ON i.id = e.action_item_id JOIN qms_department_comments c ON c.id = i.dept_comment_id
                  JOIN """ + " " + records + " ON r.type = c.record_type AND r.id = c.record_id",
                cols(p("record_type", "Record type"), t("record_number", "Record number"), t("title", "Record title"), p("record_status", "Record status"), t("extension_of", "Extension of"),
                     d("previous_date", "Target date before"), d("new_date", "Extended to"), n("extended_days", "Extended by (days)"), n("extension_no", "Extension no."), p("reason_group", "Reason group"),
                     t("reason", "Justification"), p("status", "Status"), t("asked_by", "Asked by"), d("asked_at", "Asked on"), t("decided_by", "Decided by"), d("decided_at", "Decided on"), t("decision_remark", "Decision remark")),
                List.of("record_number", "extension_of", "previous_date", "new_date", "extended_days", "reason", "status", "asked_by", "decided_by", "decided_at"), "asked_at"));

        add(new Source("QMS_RISKS", "Risk register", "Quality", "Risks with their FMEA scores, owner and next review.",
                "SELECT risk_number, title, status, risk_level, severity, occurrence, detectability, rpn, process_area, product_name, owner_name, next_review_date, created_at FROM qms_risk WHERE is_deleted = FALSE",
                cols(t("risk_number", "Risk number"), t("title", "Title"), p("status", "Status"), p("risk_level", "Level"), n("severity", "Severity"),
                     n("occurrence", "Occurrence"), n("detectability", "Detectability"), n("rpn", "RPN"), p("process_area", "Process or area"),
                     p("product_name", "Product"), t("owner_name", "Owner"), d("next_review_date", "Next review"), d("created_at", "Added on")),
                List.of("risk_number", "title", "risk_level", "rpn", "status", "owner_name", "next_review_date"), "rpn"));
        add(new Source("QMS_SUPPLIERS", "Suppliers", "Quality", "Suppliers with their status, criticality and next qualification.",
                "SELECT supplier_code, legal_name, category, status, criticality, country, next_requal_date, created_at FROM qms_supplier WHERE is_deleted = FALSE",
                cols(t("supplier_code", "Code"), t("legal_name", "Name"), p("category", "Category"), p("status", "Status"), p("criticality", "Criticality"),
                     p("country", "Country"), d("next_requal_date", "Next qualification"), d("created_at", "Added on")),
                List.of("supplier_code", "legal_name", "category", "status", "criticality", "next_requal_date"), "supplier_code"));
        add(new Source("QMS_EQUIPMENT", "Equipment", "Quality", "Equipment with status, next calibration and next maintenance.",
                "SELECT equipment_tag, name, status, criticality, location, manufacturer, serial_no, next_calibration_on, next_pm_on FROM qms_equipment WHERE is_deleted = FALSE",
                cols(t("equipment_tag", "Number"), t("name", "Name"), p("status", "Status"), p("criticality", "Criticality"), p("location", "Location"),
                     p("manufacturer", "Manufacturer"), t("serial_no", "Serial number"), d("next_calibration_on", "Next calibration"), d("next_pm_on", "Next maintenance")),
                List.of("equipment_tag", "name", "status", "location", "next_calibration_on", "next_pm_on"), "equipment_tag"));

        String userBase = """
            FROM users u LEFT JOIN departments dep ON dep.id = u.department_id
            WHERE u.is_deleted = FALSE AND COALESCE(u.is_system, FALSE) = FALSE""";
        String userCols = """
            u.username, TRIM(CONCAT(u.first_name, ' ', u.last_name)) AS full_name,
            COALESCE(dep.name, u.department) AS department,
            CASE WHEN u.is_active THEN 'Active' ELSE 'Disabled' END AS account_status""";

        add(new Source("USERS", "Users", "People",
                "Every user account: active or disabled, created when, last sign-in, password age.",
                "SELECT u.id AS _user_id, " + userCols + """
                , u.email, u.employee_id, u.designation,
                  CASE WHEN u.locked_until > NOW() THEN 'Locked' ELSE 'Not locked' END AS lock_status,
                  (SELECT STRING_AGG(COALESCE(r.display_name, r.name), ', ' ORDER BY r.name)
                     FROM user_roles ur JOIN roles r ON r.id = ur.role_id WHERE ur.user_id = u.id) AS roles,
                  (SELECT l.code FROM licenses l WHERE l.assigned_to_user_id = u.id AND l.is_deleted = FALSE
                      AND l.status = 'ASSIGNED' ORDER BY l.id LIMIT 1) AS licence,
                  u.created_at, u.created_by, u.last_login_at, u.password_changed_at,
                  CAST(CURRENT_DATE - CAST(COALESCE(u.password_changed_at, u.created_at) AS date) AS integer) AS password_age_days,
                  CASE WHEN u.must_change_password THEN 'Yes' ELSE 'No' END AS must_change_password,
                  u.failed_login_attempts,
                  CASE WHEN u.is_email_verified THEN 'Yes' ELSE 'No' END AS email_verified,
                  u.updated_at, u.updated_by
                """ + userBase,
                cols(t("username", "Username"), t("full_name", "Name"), t("email", "Email"), t("employee_id", "Employee ID"),
                     p("department", "Department"), p("designation", "Designation"), p("account_status", "Account status"),
                     p("lock_status", "Locked"), t("roles", "Roles"), t("licence", "Licence"),
                     d("created_at", "Created on"), t("created_by", "Created by"), d("last_login_at", "Last sign-in"),
                     d("password_changed_at", "Password changed on"), n("password_age_days", "Password age (days)"),
                     p("must_change_password", "Must change password"), n("failed_login_attempts", "Failed sign-in attempts"),
                     p("email_verified", "Email verified"), d("updated_at", "Last changed on"), t("updated_by", "Last changed by")),
                List.of("username", "full_name", "department", "account_status", "roles", "created_at", "last_login_at", "password_changed_at"),
                "created_at"));

        add(new Source("USER_ROLES", "Role assignments", "People",
                "Which roles each user holds (one row per user and role).",
                "SELECT u.id AS _user_id, " + userCols + """
                , COALESCE(r.display_name, r.name) AS role, r.name AS role_code,
                  CASE WHEN r.is_system_role THEN 'Built-in' ELSE 'Custom' END AS role_type
                  FROM users u JOIN user_roles ur ON ur.user_id = u.id JOIN roles r ON r.id = ur.role_id
                  LEFT JOIN departments dep ON dep.id = u.department_id
                 WHERE u.is_deleted = FALSE AND COALESCE(u.is_system, FALSE) = FALSE AND r.is_deleted = FALSE""",
                cols(t("username", "Username"), t("full_name", "Name"), p("department", "Department"),
                     p("account_status", "Account status"), p("role", "Role"), t("role_code", "Role code"),
                     p("role_type", "Role type")),
                List.of("full_name", "username", "department", "role", "account_status"),
                "full_name"));

        add(new Source("PERMISSIONS", "User permissions", "People",
                "Who can do what: every permission each user has, and whether it comes from a role or a direct grant.",
                "SELECT u.id AS _user_id, " + userCols + """
                , COALESCE(pm.display_name, pm.name) AS permission, pm.name AS permission_code, pm.module AS area,
                  'Role: ' || COALESCE(r.display_name, r.name) AS granted_through,
                  CAST(NULL AS varchar) AS granted_by, CAST(NULL AS timestamp) AS granted_on
                  FROM users u JOIN user_roles ur ON ur.user_id = u.id JOIN roles r ON r.id = ur.role_id
                  JOIN role_permissions rp ON rp.role_id = r.id JOIN permissions pm ON pm.id = rp.permission_id
                  LEFT JOIN departments dep ON dep.id = u.department_id
                 WHERE u.is_deleted = FALSE AND COALESCE(u.is_system, FALSE) = FALSE
                   AND r.is_deleted = FALSE AND pm.is_deleted = FALSE
                UNION ALL
                SELECT u.id, """ + userCols + """
                , COALESCE(pm.display_name, pm.name), pm.name, pm.module,
                  CASE WHEN up.grant_type = 'REVOKE' THEN 'Direct: removed' ELSE 'Direct: granted' END,
                  up.granted_by, up.granted_at
                  FROM user_permissions up JOIN users u ON u.id = up.user_id JOIN permissions pm ON pm.id = up.permission_id
                  LEFT JOIN departments dep ON dep.id = u.department_id
                 WHERE u.is_deleted = FALSE AND COALESCE(u.is_system, FALSE) = FALSE AND pm.is_deleted = FALSE
                   AND (up.expires_at IS NULL OR up.expires_at > NOW())""",
                cols(t("username", "Username"), t("full_name", "Name"), p("department", "Department"),
                     p("account_status", "Account status"), p("permission", "Permission"), t("permission_code", "Permission code"),
                     p("area", "Area"), p("granted_through", "Granted through"), t("granted_by", "Granted by"),
                     d("granted_on", "Granted on")),
                List.of("full_name", "department", "area", "permission", "granted_through"),
                "full_name"));

        add(new Source("ROLE_PERMISSIONS", "Role definitions", "People",
                "What each role allows: one row per role and permission.",
                """
                SELECT COALESCE(r.display_name, r.name) AS role, r.name AS role_code,
                       CASE WHEN r.is_system_role THEN 'Built-in' ELSE 'Custom' END AS role_type,
                       COALESCE(pm.display_name, pm.name) AS permission, pm.name AS permission_code, pm.module AS area,
                       pm.description AS permission_description,
                       (SELECT COUNT(*) FROM user_roles x JOIN users xu ON xu.id = x.user_id
                         WHERE x.role_id = r.id AND xu.is_deleted = FALSE AND xu.is_active = TRUE) AS active_users
                  FROM roles r JOIN role_permissions rp ON rp.role_id = r.id JOIN permissions pm ON pm.id = rp.permission_id
                 WHERE r.is_deleted = FALSE AND pm.is_deleted = FALSE""",
                cols(p("role", "Role"), t("role_code", "Role code"), p("role_type", "Role type"), p("permission", "Permission"),
                     t("permission_code", "Permission code"), p("area", "Area"), t("permission_description", "What it allows"),
                     n("active_users", "Active users with this role")),
                List.of("role", "area", "permission", "permission_description"),
                "role"));

        add(new Source("DOCUMENTS", "Documents", "Documents",
                "Controlled documents: status, owner, review and expiry dates, approvals.",
                """
                SELECT d.owner_id AS _owner_id, d.author_id AS _author_id,
                       d.doc_number, d.version, d.title, COALESCE(ty.name, d.category) AS category, d.status, d.access_level, d.department,
                       d.owner_name, d.author_name, d.approved_by_name, d.approved_at, d.effective_date,
                       d.review_date, d.expiry_date,
                       CASE WHEN d.is_controlled THEN 'Controlled' ELSE 'Uncontrolled' END AS control,
                       CASE WHEN COALESCE(ty.external, FALSE) THEN 'External' ELSE 'Internal' END AS origin, d.publisher, d.edition, d.source_link,
                       CASE WHEN d.temporary THEN 'Yes' ELSE 'No' END AS temporary,
                       CASE WHEN d.emergency_reason IS NULL THEN 'No' WHEN d.emergency_checked_at IS NULL THEN 'Yes, not approved yet' ELSE 'Yes, checked' END AS emergency_release,
                       d.emergency_reason, d.emergency_check_by,
                       d.site, d.process, INITCAP(d.risk_level) AS risk_level, d.retention_category, d.paper_location,
                       CASE WHEN d.status <> 'UNDER_REVIEW' THEN NULL WHEN d.step = 'REVIEW' THEN 'Review' ELSE 'Approval' END AS step,
                       CASE WHEN d.status = 'UNDER_REVIEW' THEN d.step_due_on END AS step_due_on,
                       d.submitted_at, d.approved_at::date - d.submitted_at::date AS days_to_approve, d.closing_reason,
                       d.closed_on, d.retain_until, CASE WHEN d.archived_at IS NULL THEN 'No' ELSE 'Yes' END AS archived,
                       (SELECT 'Yes: ' || h.reason FROM dms_holds h WHERE h.doc_number = d.doc_number AND h.lifted_at IS NULL) AS legal_hold,
                       d.download_count, d.created_at, d.updated_at
                  FROM dms_documents d LEFT JOIN dms_types ty ON ty.code = d.category WHERE d.is_deleted = FALSE""",
                cols(t("doc_number", "Document number"), t("version", "Version"), t("title", "Title"), p("category", "Category"),
                     p("status", "Status"), p("access_level", "Access level"), p("department", "Department"),
                     t("owner_name", "Owner"), t("author_name", "Author"), t("approved_by_name", "Approved by"),
                     d("approved_at", "Approved on"), d("effective_date", "Effective from"), d("review_date", "Review due"),
                     d("expiry_date", "Expires on"), p("control", "Copy control"), n("download_count", "Downloads"),
                     p("origin", "Origin"), t("publisher", "Publisher"), t("edition", "Edition"), t("source_link", "Link"), p("temporary", "Temporary instruction"),
                     p("emergency_release", "Emergency release"), t("emergency_reason", "Emergency reason"), d("emergency_check_by", "Emergency approval by"),
                     p("site", "Site"), p("process", "Process"), p("risk_level", "Risk level"), p("retention_category", "Retention category"),
                     t("paper_location", "Paper original"), p("step", "Current step"), d("step_due_on", "Step due on"),
                     d("submitted_at", "Sent for review on"), n("days_to_approve", "Days to approval"), t("closing_reason", "Closing reason"),
                     d("closed_on", "Closed on"), d("retain_until", "Keep until"), p("archived", "In the archive"), t("legal_hold", "Legal hold"),
                     d("created_at", "Created on"), d("updated_at", "Last changed on")),
                List.of("doc_number", "title", "category", "status", "department", "owner_name", "effective_date", "review_date"),
                "doc_number"));

        add(new Source("DOCUMENT_APPROVALS", "Document approvals", "Documents",
                "Every review and approval of a document: who was asked, what they decided and how long it took.",
                """
                SELECT d.owner_id AS _owner_id, d.author_id AS _author_id, d.access_level AS _access_level, a.approver_id AS _approver_id,
                       d.doc_number, d.version, d.title, COALESCE(ty.name, d.category) AS category, d.department,
                       CASE a.step WHEN 'REVIEW' THEN 'Review' ELSE 'Approval' END AS step,
                       a.approver_name, a.decided_by_name AS stand_in,
                       CASE a.decision WHEN 'UNDER_REVIEW' THEN 'Waiting' WHEN 'APPROVED' THEN 'Approved' WHEN 'REJECTED' THEN 'Returned'
                                       ELSE 'No longer needed' END AS decision,
                       a.comments, a.created_at AS asked_at, a.decided_at,
                       COALESCE(a.decided_at::date, CURRENT_DATE) - COALESCE(d.submitted_at, a.created_at)::date AS days_since_submission,
                       CASE WHEN a.decision = 'UNDER_REVIEW' AND a.step = COALESCE(d.step, 'APPROVAL') AND d.step_due_on < CURRENT_DATE THEN 'Yes' ELSE 'No' END AS overdue
                  FROM dms_document_approvals a
                  JOIN dms_documents d ON d.id = a.document_id
                  LEFT JOIN dms_types ty ON ty.code = d.category""",
                cols(t("doc_number", "Document number"), t("version", "Version"), t("title", "Title"), p("category", "Category"),
                     p("department", "Department"), p("step", "Step"), t("approver_name", "Person"), t("stand_in", "Decided by (stand-in)"),
                     p("decision", "Decision"), t("comments", "Comments"), d("asked_at", "Asked on"), d("decided_at", "Decided on"),
                     n("days_since_submission", "Days since submission"), p("overdue", "Overdue")),
                List.of("doc_number", "version", "title", "step", "approver_name", "decision", "decided_at", "days_since_submission"),
                "asked_at"));

        add(new Source("DOCUMENT_DOWNLOADS", "Document downloads", "Documents",
                "Who downloaded which document and when, and whether they acknowledged reading it.",
                """
                SELECT l.user_id AS _user_id, d.owner_id AS _owner_id, d.author_id AS _author_id,
                       d.access_level AS _access_level,
                       l.downloaded_at, l.username, TRIM(CONCAT(u.first_name, ' ', u.last_name)) AS full_name,
                       COALESCE(dep.name, u.department) AS department,
                       l.doc_number, l.version, d.title,
                       CASE l.kind WHEN 'MARKED' THEN 'Uncontrolled copy' WHEN 'VIEW' THEN 'Read on screen' WHEN 'PRINT' THEN 'Printed' WHEN 'COPY' THEN 'Issued copy' WHEN 'SOURCE' THEN 'Source file' ELSE 'Original' END AS copy_type,
                       CASE WHEN l.acknowledged THEN 'Yes' ELSE 'No' END AS acknowledged, l.acknowledged_at,
                       l.ip_address
                  FROM dms_download_logs l
                  LEFT JOIN dms_documents d ON d.id = l.document_id
                  LEFT JOIN users u ON u.id = l.user_id
                  LEFT JOIN departments dep ON dep.id = u.department_id""",
                cols(d("downloaded_at", "Downloaded on"), t("username", "Username"), t("full_name", "Name"),
                     p("department", "Department"), t("doc_number", "Document number"), t("version", "Version"),
                     t("title", "Title"), p("copy_type", "Copy type"), p("acknowledged", "Acknowledged"),
                     d("acknowledged_at", "Acknowledged on"), t("ip_address", "IP address")),
                List.of("downloaded_at", "full_name", "department", "doc_number", "title", "copy_type", "acknowledged"),
                "downloaded_at"));

        add(new Source("DOCUMENT_COPIES", "Document copies", "Documents",
                "Every numbered copy: who keeps it, where it is, and what became of it.",
                """
                SELECT d.owner_id AS _owner_id, d.author_id AS _author_id, d.access_level AS _access_level, c.custodian_id AS _custodian_id,
                       c.copy_number, c.doc_number, c.version, d.title, INITCAP(d.status) AS document_status,
                       CASE c.type WHEN 'CONTROLLED' THEN 'Controlled copy' WHEN 'REFERENCE' THEN 'Reference copy'
                                   WHEN 'DISPLAY' THEN 'Display copy' WHEN 'CERTIFIED' THEN 'Certified true copy' ELSE 'Master copy' END AS copy_type,
                       INITCAP(c.medium) AS medium,
                       CASE c.status WHEN 'ISSUED' THEN 'In use' ELSE INITCAP(c.status) END AS status,
                       CASE WHEN c.status IN ('ISSUED', 'RECALLED') THEN 'Yes' ELSE 'No' END AS outstanding,
                       CASE WHEN c.status = 'RECALLED' AND c.return_by < CURRENT_DATE THEN 'Yes' ELSE 'No' END AS overdue,
                       c.custodian_name, c.department, c.location, c.reason, c.issued_by_name, c.issued_at, c.received_at, c.expires_on,
                       c.recalled_at, c.recall_reason, c.return_by, c.closed_at, c.closed_by_name, c.closing_note,
                       old.copy_number AS replaces, INITCAP(old.status) AS replaced_copy_was
                  FROM dms_copies c
                  JOIN dms_documents d ON d.id = c.document_id
                  LEFT JOIN dms_copies old ON old.id = c.replaces_id""",
                cols(t("copy_number", "Copy number"), t("doc_number", "Document number"), t("version", "Version"), t("title", "Title"),
                     p("document_status", "Document status"), p("copy_type", "Copy type"), p("medium", "Printed or electronic"), p("status", "Copy status"),
                     p("outstanding", "Outstanding"), p("overdue", "Overdue"), t("custodian_name", "Keeper"), p("department", "Department"),
                     t("location", "Location"), t("reason", "Reason"), t("issued_by_name", "Issued by"), d("issued_at", "Issued on"),
                     d("received_at", "Received on"), d("expires_on", "Valid until"), d("recalled_at", "Recalled on"), t("recall_reason", "Recall reason"),
                     d("return_by", "Return by"), d("closed_at", "Closed on"), t("closed_by_name", "Closed by"), t("closing_note", "Closing remark"),
                     t("replaces", "Replaces copy"), p("replaced_copy_was", "Replaced copy was")),
                List.of("copy_number", "version", "title", "copy_type", "status", "custodian_name", "department", "location", "issued_at"),
                "issued_at"));
        add(new Source("DOCUMENT_CHANGES", "Document change requests", "Documents",
                "Every request to create, change or retire a document, with its decision and open actions.",
                """
                SELECT r.requested_by_id AS _requested_by_id,
                       EXISTS (SELECT 1 FROM dms_documents x WHERE x.doc_number = r.doc_number AND x.access_level = 'TOP_SECRET') AS _secret, r.number, CASE r.kind WHEN 'NEW' THEN 'New document' WHEN 'CHANGE' THEN 'Change' ELSE 'Retire' END AS kind,
                       CASE r.status WHEN 'OPEN' THEN 'Waiting for decision' WHEN 'INFO' THEN 'More information needed' WHEN 'DEFERRED' THEN 'Put off' WHEN 'ACCEPTED' THEN 'In work' ELSE INITCAP(r.status) END AS status,
                       CASE r.category WHEN 'PROCESS' THEN 'Process change' WHEN 'REGULATORY' THEN 'Regulatory update' WHEN 'REVIEW' THEN 'Periodic review finding'
                                       WHEN 'ADMINISTRATIVE' THEN 'Administrative update' ELSE INITCAP(r.category) END AS category,
                       CASE WHEN r.urgent THEN 'Yes' ELSE 'No' END AS urgent, r.deferred_until,
                       r.doc_number, r.title, r.reason, r.wanted_by, r.requested_by_name, r.requested_at, r.decided_by_name, r.decided_at, r.decision_note,
                       (r.decided_at::date - r.requested_at::date) AS days_to_decide, d.version AS carried_out_by,
                       (SELECT COUNT(*) FROM dms_change_items i WHERE i.request_id = r.id AND i.affected AND i.done_at IS NULL) AS open_actions,
                       (SELECT COUNT(*) FROM dms_change_items i WHERE i.request_id = r.id AND i.affected AND i.done_at IS NULL AND i.due_on < CURRENT_DATE) AS overdue_actions,
                       r.closed_at, r.closed_by_name, r.closing_note
                  FROM dms_change_requests r
                  LEFT JOIN dms_documents d ON d.id = r.document_id""",
                cols(t("number", "Request number"), p("kind", "Kind"), p("status", "Status"), p("category", "Category"), p("urgent", "Urgent"), d("deferred_until", "Put off until"), t("doc_number", "Document number"), t("title", "Title"), t("reason", "Reason"),
                     d("wanted_by", "Needed by"), t("requested_by_name", "Asked by"), d("requested_at", "Asked on"), t("decided_by_name", "Decided by"),
                     d("decided_at", "Decided on"), t("decision_note", "Decision note"), n("days_to_decide", "Days to decision"), t("carried_out_by", "New version"),
                     n("open_actions", "Open actions"), n("overdue_actions", "Overdue actions"), d("closed_at", "Closed on"), t("closed_by_name", "Closed by"), t("closing_note", "Closing remark")),
                List.of("number", "kind", "doc_number", "title", "status", "requested_by_name", "requested_at", "open_actions"),
                "requested_at"));
        add(new Source("DOCUMENT_READINGS", "Required reading", "Documents",
                "Everyone who was asked to read a document version, by when, and when they confirmed it.",
                """
                SELECT r.user_id AS _user_id, d.access_level AS _access_level, d.owner_id AS _owner_id, d.author_id AS _author_id,
                       r.doc_number, r.version, d.title, r.user_name, r.department, r.asked_at, r.due_on, r.read_at,
                       CASE WHEN r.read_at IS NOT NULL AND r.read_at::date > r.due_on THEN 'Read late' WHEN r.read_at IS NOT NULL THEN 'Read'
                            WHEN r.ended_at IS NOT NULL THEN 'No longer needed' WHEN r.due_on < CURRENT_DATE THEN 'Overdue' ELSE 'Open' END AS status,
                       CASE WHEN r.read_at IS NULL AND r.ended_at IS NULL AND r.due_on < CURRENT_DATE THEN CURRENT_DATE - r.due_on END AS days_late, r.end_reason
                  FROM dms_readings r JOIN dms_documents d ON d.id = r.document_id""",
                cols(t("doc_number", "Document number"), t("version", "Version"), t("title", "Title"), t("user_name", "Reader"), p("department", "Department"),
                     p("status", "Status"), d("asked_at", "Asked on"), d("due_on", "Due on"), d("read_at", "Confirmed on"), n("days_late", "Days late"), t("end_reason", "Remark")),
                List.of("doc_number", "version", "title", "user_name", "department", "status", "due_on", "read_at"),
                "asked_at"));
        add(new Source("TRAINING", "Training assignments", "Training",
                "Every training assignment: who, which programme, due date, status, score.",
                """
                SELECT e.user_id AS _user_id,
                       e.user_name AS person, u.username, COALESCE(dep.name, e.user_department) AS department,
                       p.code AS program_code, p.title AS program, p.category,
                       CASE WHEN p.is_mandatory THEN 'Mandatory' ELSE 'Optional' END AS mandatory,
                       e.status, e.due_date, e.started_at, e.completed_at, e.progress_percent, e.last_score,
                       e.attempts_used, e.assigned_by_name, e.created_at AS assigned_on,
                       CASE WHEN e.status NOT IN ('COMPLETED', 'WAIVED', 'CANCELLED', 'EXPIRED', 'RETRAINING') AND e.due_date < CURRENT_DATE
                            THEN 'Overdue' ELSE 'On time' END AS timeliness,
                       e.waiver_reason
                  FROM lms_enrollments e JOIN lms_programs p ON p.id = e.program_id
                  LEFT JOIN users u ON u.id = e.user_id LEFT JOIN departments dep ON dep.id = u.department_id
                 WHERE e.is_deleted = FALSE""",
                cols(t("person", "Name"), t("username", "Username"), p("department", "Department"),
                     t("program_code", "Programme code"), p("program", "Programme"), p("category", "Category"),
                     p("mandatory", "Mandatory"), p("status", "Status"), d("due_date", "Due on"),
                     d("started_at", "Started on"), d("completed_at", "Completed on"), n("progress_percent", "Progress %"),
                     n("last_score", "Score"), n("attempts_used", "Attempts"), t("assigned_by_name", "Assigned by"),
                     d("assigned_on", "Assigned on"), p("timeliness", "Overdue?"), t("waiver_reason", "Waiver reason")),
                List.of("person", "department", "program", "mandatory", "status", "due_date", "completed_at", "timeliness"),
                "due_date"));

        add(new Source("CERTIFICATES", "Training certificates", "Training",
                "Certificates issued for completed training, with expiry dates.",
                """
                SELECT c.user_id AS _user_id,
                       c.certificate_number, c.user_name AS person, COALESCE(dep.name, u.department) AS department,
                       c.program_code, c.program_title AS program, c.status, c.issued_date, c.expiry_date,
                       c.score_achieved, c.issuer, c.revoked_reason
                  FROM lms_certificates c LEFT JOIN users u ON u.id = c.user_id
                  LEFT JOIN departments dep ON dep.id = u.department_id""",
                cols(t("certificate_number", "Certificate number"), t("person", "Name"), p("department", "Department"),
                     t("program_code", "Programme code"), p("program", "Programme"), p("status", "Status"),
                     d("issued_date", "Issued on"), d("expiry_date", "Expires on"), n("score_achieved", "Score"),
                     t("issuer", "Issued by"), t("revoked_reason", "Revoked because")),
                List.of("person", "department", "program", "certificate_number", "issued_date", "expiry_date", "status"),
                "expiry_date"));

        add(new Source("PROGRAMS", "Training programmes", "Training",
                "The training catalogue with how many people are assigned and how many have completed.",
                """
                SELECT p.code, p.title, p.category, p.department, p.status,
                       CASE WHEN p.is_mandatory THEN 'Mandatory' ELSE 'Optional' END AS mandatory,
                       p.estimated_duration_minutes, p.certificate_validity_years,
                       CASE WHEN p.assessment_required THEN 'Yes' ELSE 'No' END AS assessment,
                       p.pass_score, p.owner_name, p.created_at,
                       (SELECT COUNT(*) FROM lms_enrollments e WHERE e.program_id = p.id AND e.is_deleted = FALSE
                           AND e.status NOT IN ('CANCELLED', 'EXPIRED', 'RETRAINING')) AS assigned,
                       (SELECT COUNT(*) FROM lms_enrollments e WHERE e.program_id = p.id AND e.is_deleted = FALSE
                           AND e.status IN ('COMPLETED', 'WAIVED')) AS completed,
                       (SELECT ROUND(100.0 * COUNT(*) FILTER (WHERE e.status IN ('COMPLETED', 'WAIVED'))
                                     / NULLIF(COUNT(*), 0), 1)
                          FROM lms_enrollments e WHERE e.program_id = p.id AND e.is_deleted = FALSE
                           AND e.status NOT IN ('CANCELLED', 'EXPIRED', 'RETRAINING')) AS compliance_pct
                  FROM lms_programs p WHERE p.is_deleted = FALSE""",
                cols(t("code", "Code"), t("title", "Programme"), p("category", "Category"), p("department", "Department"),
                     p("status", "Status"), p("mandatory", "Mandatory"), n("estimated_duration_minutes", "Duration (min)"),
                     n("certificate_validity_years", "Certificate valid (years)"), p("assessment", "Assessment"),
                     n("pass_score", "Pass mark"), t("owner_name", "Owner"), d("created_at", "Created on"),
                     n("assigned", "Assigned"), n("completed", "Completed"), n("compliance_pct", "Compliance %")),
                List.of("code", "title", "category", "mandatory", "assigned", "completed", "compliance_pct"),
                "title"));

        add(new Source("AUDIT_TRAIL", "Audit trail", "System",
                "Every recorded action: who did what, when, on which record, and whether it succeeded.",
                """
                SELECT a.event_timestamp, a.username, a.user_full_name AS full_name, a.user_department AS department,
                       a.user_role AS role, a.action, a.module, a.entity_type, a.entity_id, a.description,
                       a.signature_meaning, a.signature_reason,
                       a.outcome, a.error_message, a.ip_address
                  FROM audit_logs a""",
                cols(d("event_timestamp", "When"), t("username", "Username"), t("full_name", "Name"),
                     p("department", "Department"), p("role", "Role"), p("action", "Action"), p("module", "Area"),
                     t("entity_type", "Record type"), n("entity_id", "Record ID"), t("description", "What happened"),
                     t("signature_meaning", "Signed for"), t("signature_reason", "Reason given"),
                     p("outcome", "Outcome"), t("error_message", "Error"), t("ip_address", "IP address")),
                List.of("event_timestamp", "full_name", "department", "action", "module", "description", "signature_reason", "outcome"),
                "event_timestamp"));
    }

    // ── Lookup ────────────────────────────────────────────────────────────
    public static Source get(String key) {
        return SOURCES.get(key == null || key.isBlank() ? "QMS" : key);
    }

    public static Collection<Source> all() { return SOURCES.values(); }

    // ── Access ────────────────────────────────────────────────────────────
    public Caller caller() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        Set<String> a = new HashSet<>();
        if (auth != null) for (GrantedAuthority g : auth.getAuthorities()) a.add(g.getAuthority());
        Long uid = orgSecurity.currentUser().map(User::getId).orElse(null);
        Set<String> hod = new HashSet<>();
        if (uid != null) {
            jdbc.queryForList("SELECT LOWER(TRIM(name)) FROM departments WHERE hod_user_id = ? AND is_deleted = FALSE",
                    String.class, uid).forEach(hod::add);
        }
        return new Caller(uid, a, orgSecurity.isSuperAdmin(), orgSecurity.isCurrentUserQaHead(),
                documentAccess.currentViewer(), hod);
    }

    /**
     * Row rule for this caller on this source, or empty when the caller may
     * not use the source at all.
     */
    /** Leaves out the permissions of products this installation does not have. */
    private Scope permissionsHere() {
        List<Object> hidden = new ArrayList<>();
        jdbc.query("SELECT module, name FROM permissions", rs -> {
            if (!products.allowsPermission(rs.getString(1), rs.getString(2))) hidden.add(rs.getString(2));
        });
        return hidden.isEmpty() ? Scope.all()
                : new Scope("permission_code NOT IN (" + String.join(", ", Collections.nCopies(hidden.size(), "?")) + ")", hidden);
    }

    public Optional<Scope> scope(Source s, Caller c) {
        if (!products.hasArea(s.key())) return Optional.empty();
        switch (s.key()) {
            case "QMS":
                return Optional.of(Scope.all());   // unchanged from the original builder
            case "QMS_CAPA_LOG": case "QMS_CHANGE_LOG": case "QMS_DEVIATION_LOG": case "QMS_ACTIONS": case "QMS_EXTENSIONS":
                return qmsScope();
            case "QMS_RISKS": case "QMS_SUPPLIERS": case "QMS_EQUIPMENT":
                return c.superAdmin() || c.has("REGISTER_VIEW") ? Optional.of(Scope.all()) : Optional.empty();
            case "USERS": case "USER_ROLES": case "PERMISSIONS": case "ROLE_PERMISSIONS":
                // Not USER_VIEW: every role carries it (for user pickers). People
                // reports are for administrators, the QA head and auditors.
                return c.admin() || c.qaHead() || c.has("PERM_VIEW", "PERM_MANAGE", "ROLE_VIEW", "ROLE_MANAGE",
                        "USER_CREATE", "USER_UPDATE", "AUDIT_VIEW", "ROLE_AUDITOR")
                        ? Optional.of(s.columns().containsKey("permission_code") ? permissionsHere() : Scope.all()) : Optional.empty();
            case "DOCUMENTS":
                return Optional.of(documentScope(c, "access_level", "status", "department"));
            case "DOCUMENT_APPROVALS": {
                if (c.superAdmin()) return Optional.of(Scope.all());
                if (c.docViewer().manager()) {
                    return Optional.of(new Scope("(_access_level <> 'TOP_SECRET' OR _owner_id = ? OR _author_id = ? OR _approver_id = ?)",
                            List.of(uid(c), uid(c), uid(c))));
                }
                return Optional.of(new Scope("(_owner_id = ? OR _author_id = ? OR _approver_id = ?)", List.of(uid(c), uid(c), uid(c))));
            }
            case "DOCUMENT_READINGS": case "DOCUMENT_DOWNLOADS": {
                if (c.superAdmin()) return Optional.of(Scope.all());
                if (c.docViewer().manager()) {
                    return Optional.of(new Scope("(_access_level IS NULL OR _access_level <> 'TOP_SECRET' OR _owner_id = ? OR _author_id = ?)",
                            List.of(uid(c), uid(c))));
                }
                return Optional.of(new Scope("_user_id = ?", List.of(uid(c))));   // your own downloads
            }
            case "DOCUMENT_CHANGES":
                return Optional.of(c.superAdmin() ? Scope.all() : c.docViewer().manager() || c.has("DMS_CHANGE") ? new Scope("(NOT _secret OR _requested_by_id = ?)", List.of(uid(c)))
                        : new Scope("_requested_by_id = ?", List.of(uid(c))));   // the requests you raised
            case "DOCUMENT_COPIES": {
                if (c.superAdmin()) return Optional.of(Scope.all());
                if (c.docViewer().manager() || c.has("DMS_ISSUE_COPY")) {
                    return Optional.of(new Scope("(_access_level <> 'TOP_SECRET' OR _owner_id = ? OR _author_id = ? OR _custodian_id = ?)",
                            List.of(uid(c), uid(c), uid(c))));
                }
                return Optional.of(new Scope("_custodian_id = ?", List.of(uid(c))));   // the copies you keep
            }
            case "TRAINING": case "CERTIFICATES": {
                if (c.admin() || c.qaHead() || c.has("ROLE_QA_MANAGER", "ROLE_TRAINING_MANAGER", "ROLE_QA_HEAD",
                        "ROLE_AUDITOR", "LMS_CREATE", "LMS_UPDATE")) return Optional.of(Scope.all());
                if (!c.hodDepartments().isEmpty()) {
                    String in = String.join(", ", Collections.nCopies(c.hodDepartments().size(), "?"));
                    List<Object> ps = new ArrayList<>(); ps.add(uid(c)); ps.addAll(c.hodDepartments());
                    return Optional.of(new Scope("(_user_id = ? OR LOWER(TRIM(department)) IN (" + in + "))", ps));
                }
                return Optional.of(new Scope("_user_id = ?", List.of(uid(c))));
            }
            case "PROGRAMS":
                return Optional.of(Scope.all());
            case "AUDIT_TRAIL":
                return c.admin() || c.qaHead() || c.has("AUDIT_VIEW", "ROLE_AUDITOR", "ROLE_QA_MANAGER", "ROLE_QA_HEAD")
                        ? Optional.of(Scope.all()) : Optional.empty();
            default:
                return Optional.empty();
        }
    }

    /** The records this person may open: the same rule as QmsAccess.canView, without single invitations to comment. */
    private Optional<Scope> qmsScope() {
        var me = qmsAccess.me();
        if (me.systemAccount()) return Optional.of(Scope.all());
        List<String> any = new ArrayList<>();
        List<Object> ps = new ArrayList<>();
        for (QmsRecordType t : QmsAction.recordTypes()) {
            if (!me.has(t, QmsAction.VIEW)) continue;
            ps.add(t.name());
            if (me.seesAll(t)) { any.add("_type = ?"); continue; }
            String own = "_raised_by_id = ? OR _assigned_to_id = ?";
            ps.add(me.id()); ps.add(me.id());
            if (me.seesDepartment(t) && !me.departments().isEmpty()) {
                own += " OR _department_id IN (" + String.join(", ", Collections.nCopies(me.departments().size(), "?")) + ")";
                ps.addAll(me.departments());
            }
            any.add("(_type = ? AND (" + own + "))");
        }
        return any.isEmpty() ? Optional.empty() : Optional.of(new Scope("(" + String.join(" OR ", any) + ")", ps));
    }

    /** Same rule as DocumentAccessService.canRead, written against the sub-select's columns. */
    private static Scope documentScope(Caller c, String accessCol, String statusCol, String deptCol) {
        var v = c.docViewer();
        if (v.superAdmin()) return Scope.all();
        List<Object> ps = new ArrayList<>();
        StringBuilder w = new StringBuilder("(_owner_id = ? OR _author_id = ?");
        ps.add(uid(c)); ps.add(uid(c));
        if (v.manager()) {
            w.append(" OR ").append(accessCol).append(" <> 'TOP_SECRET')");
            return new Scope(w.toString(), ps);
        }
        if (v.decider()) {
            w.append(" OR (").append(statusCol).append(" IN ('UNDER_REVIEW', 'APPROVED') AND ").append(accessCol).append(" <> 'TOP_SECRET')");
        }
        if (!v.library()) return new Scope(w.append(")").toString(), ps);
        w.append(" OR (").append(statusCol).append(" = 'EFFECTIVE' AND (").append(accessCol).append(" = 'PUBLIC'");
        if (!v.departments().isEmpty()) {
            w.append(" OR (").append(accessCol).append(" = 'RESTRICTED' AND LOWER(TRIM(").append(deptCol).append(")) IN (")
             .append(String.join(", ", Collections.nCopies(v.departments().size(), "?"))).append("))");
            ps.addAll(v.departments());
        }
        w.append(")))");
        return new Scope(w.toString(), ps);
    }

    private static Long uid(Caller c) { return c.userId() == null ? -1L : c.userId(); }
}
