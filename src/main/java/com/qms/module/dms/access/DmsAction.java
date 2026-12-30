package com.qms.module.dms.access;

/** What a person can be allowed to do in DMS. Each one is the permission DMS_&lt;name&gt; in Admin. */
public enum DmsAction {
    VIEW("View Documents"),
    DOWNLOAD("Download Documents"),
    /** Effective documents without the UNCONTROLLED COPY mark. */
    DOWNLOAD_ORIGINAL("Download Original Files"),
    /** Every status and level except Top Secret, with history and readers. */
    VIEW_ALL("View All Documents"),
    /** New documents and versions, and work on one's own drafts. */
    UPLOAD("Upload Documents"),
    /** Work on anyone's drafts; change owner and approvers. */
    UPDATE("Update Documents"),
    /** First step of types that are reviewed before they are approved. */
    CHECK("Review Documents Before Approval"),
    APPROVE("Approve Documents"),
    PUBLISH("Make Documents Effective"),
    OBSOLETE("Mark Documents Obsolete"),
    REVIEW("Periodic Document Review"),
    /** Accept or decline requests for new and changed documents. */
    CHANGE("Decide Document Changes"),
    /** Effective first, approved afterwards. */
    EMERGENCY("Emergency Release"),
    /** Issue, replace, transfer, recall and close copies. */
    ISSUE_COPY("Manage Document Copies"),
    /** Issue certified true copies, together with ISSUE_COPY. */
    CERTIFY("Certify True Copies"),
    ARCHIVE_DOWNLOAD("Download Old Versions"),
    /** Move closed versions to the archive and back; place and lift legal holds. */
    RETENTION("Archive and Legal Hold"),
    NUMBERING("Document Numbering"),
    SETTINGS("Document Settings");

    private final String label;

    DmsAction(String label) { this.label = label; }

    public String label()      { return label; }
    public String permission() { return "DMS_" + name(); }
}
