package com.qms.module.qms.common.access;

import com.qms.common.enums.QmsRecordType;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.qms.common.enums.QmsRecordType.*;

/**
 * Everything a person can do on a QMS record that an admin gives or takes away.
 * Each action is one permission per record type (CAPA_SUBMIT, DEVIATION_SUBMIT …),
 * created by V129. The permission says what a person may do; the {@link Reach}
 * says on which records.
 */
public enum QmsAction {
    VIEW                         ("% View", Reach.RECORD),
    CREATE                       ("% Create", Reach.OWN),
    SUBMIT                       ("% Submit", Reach.OWN),
    DEPT_REVIEW                  ("Department % Review", Reach.DEPARTMENT),
    DEPT_APPROVAL                ("Department % Approval", Reach.DEPARTMENT),
    QA_EVALUATION                ("QA % Evaluation", Reach.ALL),
    QA_INVITE_DEPARTMENTS        ("QA % Invite Departments", Reach.ALL),
    DEPT_COMMENT                 ("Department % Comment", Reach.INVITED),
    QA_COMPLETE_COMMENTS         ("QA % Complete Comments", Reach.ALL),
    RA_EVALUATION                ("RA % Evaluation", Reach.ALL, DEVIATION, CHANGE_CONTROL),
    QA_CUSTOMER_COMMENT          ("QA % Customer Comment", Reach.ALL, DEVIATION, CHANGE_CONTROL),
    SITE_HEAD_APPROVAL           ("Site Head % Approval", Reach.ALL, CAPA, DEVIATION, INCIDENT, CHANGE_CONTROL),
    HEAD_QA_APPROVAL             ("Head QA % Approval", Reach.ALL, CAPA, DEVIATION, INCIDENT, CHANGE_CONTROL),
    DEPT_ATTACHMENT_UPLOAD       ("Department % Attachment Upload", Reach.INVITED, CAPA, DEVIATION, INCIDENT, CHANGE_CONTROL),
    HEAD_QA_ATTACHMENT_APPROVAL  ("Head QA % Attachment Approval", Reach.ALL, CAPA, DEVIATION, INCIDENT, CHANGE_CONTROL),
    QA_COMPLETE_ATTACHMENTS      ("QA % Complete Attachments", Reach.ALL, CAPA, DEVIATION, INCIDENT, CHANGE_CONTROL),
    DEPT_VERIFICATION            ("Department % Verification", Reach.DEPARTMENT, CAPA, DEVIATION, INCIDENT),
    QA_VERIFICATION              ("QA % Verification", Reach.ALL, CHANGE_CONTROL),
    QA_VERIFICATION_REVIEW       ("QA % Verification Review", Reach.ALL, CAPA, DEVIATION, INCIDENT),
    HEAD_QA_CLOSURE              ("Head QA % Closure", Reach.ALL),
    DEPT_EFFECTIVENESS_SUBMIT    ("Department % Effectiveness Submit", Reach.DEPARTMENT, CAPA),
    QA_EFFECTIVENESS_REVIEW      ("QA % Effectiveness Review", Reach.ALL, CAPA),
    LINK_DOCUMENTS               ("% Link Documents", Reach.ALL, CHANGE_CONTROL),
    MARK_NOTIFICATION_SENT       ("% Mark Notification Sent", Reach.ALL, CHANGE_CONTROL),
    RAISE_DEVIATION              ("% Raise Deviation", Reach.ALL, INCIDENT),
    RAISE_CAPA                   ("% Raise CAPA", Reach.RECORD, DEVIATION, INCIDENT, MARKET_COMPLAINT, CHANGE_CONTROL),
    CHANGE_CATEGORY              ("% Change Category", Reach.ALL, CAPA),
    LINE_ITEMS                   ("% Line Items", Reach.RECORD),
    REJECT                       ("% Reject", Reach.RECORD),
    SEND_BACK                    ("% Send Back", Reach.RECORD),
    RETURN_TO_DRAFT              ("% Return To Draft", Reach.OWN),
    REOPEN                       ("% Reopen", Reach.ALL),
    EXTENSION_REQUEST            ("% Extension Request", Reach.RECORD),
    EXTENSION_APPROVAL_1         ("% Extension Approval 1", Reach.DEPARTMENT),
    EXTENSION_APPROVAL_2         ("% Extension Approval 2", Reach.ALL),
    PRINT_REPORT                 ("% Print Report", Reach.RECORD),
    EXPORT                       ("% Export", Reach.ALL),
    BULK_IMPORT                  ("% Bulk Import", Reach.ALL);

    /** Which records a permission works on. */
    public enum Reach {
        /** Records the person raised or was assigned. */
        OWN,
        /** Records of the person's department, or of a department they head. */
        DEPARTMENT,
        /** Records their department was asked to comment on or upload files for. */
        INVITED,
        /** Every record of that type. */
        ALL,
        /** Records the person can see anyway. */
        RECORD
    }

    /** The record types that have these permissions, with their code prefix and name. */
    private static final Map<QmsRecordType, String[]> TYPES = new EnumMap<>(Map.of(
            CAPA,             new String[] {"CAPA", "CAPA"},
            DEVIATION,        new String[] {"DEVIATION", "Deviation"},
            INCIDENT,         new String[] {"INCIDENT", "Incident"},
            MARKET_COMPLAINT, new String[] {"COMPLAINT", "Complaint"},
            CHANGE_CONTROL,   new String[] {"CHANGE_CONTROL", "Change Control"}));

    private final String label;
    private final Reach reach;
    private final Set<QmsRecordType> types;

    QmsAction(String label, Reach reach, QmsRecordType... types) {
        this.label = label;
        this.reach = reach;
        this.types = types.length == 0
                ? EnumSet.of(CAPA, DEVIATION, INCIDENT, MARKET_COMPLAINT, CHANGE_CONTROL)
                : EnumSet.copyOf(Arrays.asList(types));
    }

    public Reach reach() { return reach; }

    public boolean existsFor(QmsRecordType type) { return types.contains(type); }

    /** The permission's name, e.g. CHANGE_CONTROL_QA_EVALUATION. */
    public String permission(QmsRecordType type) { return TYPES.get(type)[0] + "_" + name(); }

    /** The permission as an admin sees it, e.g. "QA Change Control Evaluation". */
    public String label(QmsRecordType type) {
        String l = this == QA_EVALUATION && type == MARKET_COMPLAINT ? "QA % Investigation"
                 : this == DEPT_VERIFICATION && type == DEVIATION    ? "Department % Investigation" : label;
        return l.replace("%", TYPES.get(type)[1]);
    }

    public static boolean covers(QmsRecordType type) { return TYPES.containsKey(type); }

    public static Set<QmsRecordType> recordTypes() { return TYPES.keySet(); }

    /** The permission modules these belong to in Admin > Permissions. */
    public static List<String> modules() {
        return TYPES.values().stream().map(t -> "QMS_" + t[0]).toList();
    }
}
