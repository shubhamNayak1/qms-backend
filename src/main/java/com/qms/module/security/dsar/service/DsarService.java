package com.qms.module.security.dsar.service;

import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.security.dsar.entity.DsarRequest;
import com.qms.module.security.dsar.entity.DsarRequest.RequestType;
import com.qms.module.security.dsar.entity.DsarRequest.Status;
import com.qms.module.security.dsar.repository.DsarRequestRepository;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Phase 4 Stage 5E — GDPR DSAR.
 *
 * Admin workflow:
 *   create(..)        — intake, status = PENDING
 *   triage(id, me)    — assign + flip to OPEN / IN_PROGRESS
 *   fulfillAccess(id) — generates a ZIP of everything the subject touches
 *                       (owned records, authored comments, audit entries);
 *                       the ZIP bytes are returned, and the service records
 *                       the fulfilled_at timestamp. A later follow-up can
 *                       persist the ZIP to storage and record the key.
 *   reject(id, notes) — terminal REJECTED with decision reason
 *
 * DELETE requests are never executed automatically — pharma records have
 * regulatory lookback requirements that override the right-to-erasure.
 * The DPO documents the legal basis in decision_notes and marks the
 * request REJECTED or COMPLETED (with the pseudonymisation action
 * taken) by hand. This service ships the audit trail and the ACCESS
 * export; policy decisions stay with humans.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DsarService {

    private static final DateTimeFormatter TS_ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private static final Map<String, String> TABLES = Map.of(
            "CAPA",             "qms_capa",
            "DEVIATION",        "qms_deviation",
            "CHANGE_CONTROL",   "qms_change_control",
            "INCIDENT",         "qms_incident",
            "MARKET_COMPLAINT", "qms_market_complaint"
    );

    private final DsarRequestRepository requests;
    private final UserRepository        users;
    private final OrgSecurityService    orgSecurity;

    @PersistenceContext
    private EntityManager em;

    @Transactional(readOnly = true)
    public List<DsarRequest> list() { return requests.findAllByIsDeletedFalseOrderByCreatedAtDesc(); }

    @Transactional(readOnly = true)
    public DsarRequest get(Long id) {
        return requests.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("DsarRequest", id));
    }

    @Transactional
    public DsarRequest create(DsarRequest req) {
        if (req.getRequestType() == null) throw AppException.badRequest("requestType is required.");
        if (req.getSubjectUserId() == null && (req.getSubjectEmail() == null || req.getSubjectEmail().isBlank())) {
            throw AppException.badRequest("subjectUserId or subjectEmail must be supplied.");
        }
        req.setId(null);
        req.setStatus(Status.PENDING);
        return requests.save(req);
    }

    @Transactional
    public DsarRequest triage(Long id, Long assigneeId, Status nextStatus) {
        DsarRequest r = get(id);
        if (nextStatus != Status.OPEN && nextStatus != Status.IN_PROGRESS) {
            throw AppException.badRequest("triage can only advance to OPEN or IN_PROGRESS.");
        }
        if (assigneeId != null) {
            users.findById(assigneeId).orElseThrow(() -> AppException.notFound("User", assigneeId));
            r.setAssignedToId(assigneeId);
        }
        r.setStatus(nextStatus);
        return requests.save(r);
    }

    @Transactional
    public DsarRequest reject(Long id, String decisionNotes) {
        DsarRequest r = get(id);
        r.setStatus(Status.REJECTED);
        r.setDecisionNotes(decisionNotes);
        r.setFulfilledAt(LocalDateTime.now());
        return requests.save(r);
    }

    /**
     * Build the subject-access ZIP and mark the request COMPLETED. For
     * DELETE / RECTIFY requests this should NOT be called — those need
     * human decision in {@link #reject(Long, String)} or a bespoke
     * pseudonymisation path.
     */
    @Transactional
    public byte[] fulfillAccess(Long id) {
        DsarRequest r = get(id);
        if (r.getRequestType() != RequestType.ACCESS) {
            throw AppException.badRequest("fulfillAccess only valid for ACCESS requests.");
        }
        if (r.getStatus() == Status.COMPLETED || r.getStatus() == Status.REJECTED) {
            throw AppException.badRequest("Request already " + r.getStatus());
        }

        try (ByteArrayOutputStream buf = new ByteArrayOutputStream();
             ZipOutputStream       zip = new ZipOutputStream(buf)) {

            put(zip, "manifest.json", manifest(r));
            if (r.getSubjectUserId() != null) {
                for (var e : TABLES.entrySet()) {
                    byte[] csv = ownedRowsCsv(e.getValue(), r.getSubjectUserId());
                    if (csv.length > 0) {
                        put(zip, "records/" + e.getKey().toLowerCase() + ".csv", csv);
                    }
                }
                put(zip, "comments.csv",   commentsCsv(r.getSubjectUserId()));
                put(zip, "audit_trail.csv", userAuditCsv(r.getSubjectUserId()));
                put(zip, "user.json",      userProfileJson(r.getSubjectUserId()));
            }
            zip.finish();

            r.setStatus(Status.COMPLETED);
            r.setFulfilledAt(LocalDateTime.now());
            requests.save(r);
            log.info("dsar#{} ACCESS fulfilled for subject={}", r.getId(), r.getSubjectUserId());
            return buf.toByteArray();
        } catch (IOException ioe) {
            throw AppException.internalError("Failed to build DSAR export: " + ioe.getMessage());
        }
    }

    // helpers ───────────────────────────────────────────────

    private byte[] ownedRowsCsv(String table, Long subjectId) {
        var rows = em.createNativeQuery(
                "SELECT record_number, status, created_at, assigned_to_name, title"
              + "  FROM " + table
              + " WHERE (raised_by_id = :uid OR assigned_to_id = :uid)"
              + "   AND is_deleted = FALSE"
              + " ORDER BY created_at DESC")
                .setParameter("uid", subjectId)
                .getResultList();
        if (rows.isEmpty()) return new byte[0];
        StringBuilder sb = new StringBuilder("record_number,status,created_at,assignee,title\n");
        for (Object r : rows) {
            Object[] a = (Object[]) r;
            sb.append(csv(nullSafe(a[0]))).append(',')
              .append(csv(nullSafe(a[1]))).append(',')
              .append(csv(nullSafe(a[2]))).append(',')
              .append(csv(nullSafe(a[3]))).append(',')
              .append(csv(nullSafe(a[4]))).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private byte[] commentsCsv(Long subjectId) {
        var rows = em.createNativeQuery(
                "SELECT record_type, record_id, posted_at, plain_body"
              + "  FROM qms_record_comments"
              + " WHERE author_id = :uid"
              + " ORDER BY posted_at DESC")
                .setParameter("uid", subjectId)
                .getResultList();
        StringBuilder sb = new StringBuilder("record_type,record_id,posted_at,body\n");
        for (Object r : rows) {
            Object[] a = (Object[]) r;
            sb.append(csv(nullSafe(a[0]))).append(',')
              .append(csv(nullSafe(a[1]))).append(',')
              .append(csv(nullSafe(a[2]))).append(',')
              .append(csv(nullSafe(a[3]))).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private byte[] userAuditCsv(Long subjectId) {
        var rows = em.createNativeQuery(
                "SELECT record_type, record_id, record_number, change_kind, field_key,"
              + "       old_value, new_value, changed_at, changed_by_name"
              + "  FROM qms_record_change_log"
              + " WHERE changed_by_id = :uid"
              + "   AND is_deleted = FALSE"
              + " ORDER BY changed_at DESC")
                .setParameter("uid", subjectId)
                .getResultList();
        StringBuilder sb = new StringBuilder(
                "record_type,record_id,record_number,change_kind,field_key,old,new,changed_at,changed_by\n");
        for (Object r : rows) {
            Object[] a = (Object[]) r;
            for (int i = 0; i < a.length; i++) {
                sb.append(csv(nullSafe(a[i]))).append(i == a.length - 1 ? '\n' : ',');
            }
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private byte[] userProfileJson(Long subjectId) {
        User u = users.findById(subjectId).orElse(null);
        if (u == null) return "{}".getBytes(StandardCharsets.UTF_8);
        String s = "{\n"
                + "  \"id\":"           + u.getId() + ",\n"
                + "  \"username\":\""   + esc(u.getUsername())  + "\",\n"
                + "  \"email\":\""      + esc(u.getEmail())     + "\",\n"
                + "  \"firstName\":\""  + esc(u.getFirstName()) + "\",\n"
                + "  \"lastName\":\""   + esc(u.getLastName())  + "\",\n"
                + "  \"department\":\"" + esc(u.getDepartment()) + "\"\n"
                + "}";
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private byte[] manifest(DsarRequest r) {
        String by = orgSecurity.currentUser().map(User::getUsername).orElse("SYSTEM");
        String s = "{\n"
                + "  \"dsarRequestId\":" + r.getId() + ",\n"
                + "  \"requestType\":\""  + r.getRequestType() + "\",\n"
                + "  \"subjectUserId\":"  + r.getSubjectUserId() + ",\n"
                + "  \"generatedAt\":\""  + TS_ISO.format(LocalDateTime.now()) + "\",\n"
                + "  \"generatedBy\":\""  + esc(by) + "\"\n"
                + "}";
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static String csv(String v) {
        if (v == null) return "";
        boolean q = v.contains(",") || v.contains("\"") || v.contains("\n");
        String out = v.replace("\"", "\"\"");
        return q ? "\"" + out + "\"" : out;
    }
    private static String esc(String v)      { return v == null ? "" : v.replace("\"", "\\\""); }
    private static String nullSafe(Object v) { return v == null ? "" : v.toString(); }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }
}
