package com.qms.module.audit.service;

import com.qms.module.audit.entity.RecordChangeLog;
import com.qms.module.audit.entity.RecordChangeLog.ChangeKind;
import com.qms.module.audit.repository.RecordChangeLogRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import com.qms.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Phase 4 Stage 1D — single write path for column-level record audit.
 *
 * Every module's update endpoint calls one of:
 *
 *   logCreate(recordType, id, number, snapshot)
 *     one row per non-null field recording its initial value.
 *
 *   logUpdate(recordType, id, number, oldSnapshot, newSnapshot, reason, esignId)
 *     one row per field whose value changed between the two
 *     snapshots. Equal values are skipped.
 *
 *   logStatus(recordType, id, number, oldStatus, newStatus, reason, esignId)
 *     one row with change_kind = STATUS — rendered separately in
 *     the UI's audit tab.
 *
 *   logDelete(recordType, id, number, snapshot, reason, esignId)
 *     one row per non-null field recording what was there when
 *     the record was deleted (soft-delete captured this way too).
 *
 * The service stamps changed_at, changed_by_id and changed_by_name
 * from the current security context. Reads go through list() with
 * paging.
 *
 * All of these are called on the caller's transaction — the audit
 * commits with the change and nothing else does.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecordChangeLogService {

    private final RecordChangeLogRepository repo;
    private final OrgSecurityService        security;

    // ── Write path ──

    @Transactional
    public void logCreate(String recordType, Long recordId, String recordNumber, Map<String, ?> snapshot) {
        LocalDateTime now = LocalDateTime.now();
        Actor actor = resolveActor();
        for (Map.Entry<String, ?> e : safe(snapshot).entrySet()) {
            String v = toText(e.getValue());
            if (v == null || v.isBlank()) continue;
            repo.save(build(recordType, recordId, recordNumber, e.getKey(), null, null, v,
                    ChangeKind.CREATE, now, actor, null, null));
        }
    }

    @Transactional
    public void logUpdate(String recordType, Long recordId, String recordNumber,
                          Map<String, ?> before, Map<String, ?> after,
                          String reason, Long esignId) {
        LocalDateTime now = LocalDateTime.now();
        Actor actor = resolveActor();
        Map<String, ?> a = safe(after);
        Map<String, ?> b = safe(before);

        Set<String> keys = new LinkedHashSet<>(a.keySet());
        keys.addAll(b.keySet());
        for (String k : keys) {
            String oldV = toText(b.get(k));
            String newV = toText(a.get(k));
            if (Objects.equals(oldV, newV)) continue;                      // no change — skip
            repo.save(build(recordType, recordId, recordNumber, k, null, oldV, newV,
                    ChangeKind.UPDATE, now, actor, reason, esignId));
        }
    }

    @Transactional
    public void logStatus(String recordType, Long recordId, String recordNumber,
                          String oldStatus, String newStatus, String reason, Long esignId) {
        if (Objects.equals(oldStatus, newStatus)) return;
        Actor actor = resolveActor();
        repo.save(build(recordType, recordId, recordNumber, "status", "Status",
                oldStatus, newStatus,
                ChangeKind.STATUS, LocalDateTime.now(), actor, reason, esignId));
    }

    @Transactional
    public void logDelete(String recordType, Long recordId, String recordNumber,
                          Map<String, ?> snapshot, String reason, Long esignId) {
        LocalDateTime now = LocalDateTime.now();
        Actor actor = resolveActor();
        for (Map.Entry<String, ?> e : safe(snapshot).entrySet()) {
            String v = toText(e.getValue());
            if (v == null || v.isBlank()) continue;
            repo.save(build(recordType, recordId, recordNumber, e.getKey(), null, v, null,
                    ChangeKind.DELETE, now, actor, reason, esignId));
        }
    }

    /** Low-level write; most callers want logCreate/Update/Status/Delete. */
    @Transactional
    public RecordChangeLog logOne(String recordType, Long recordId, String recordNumber,
                                  String fieldKey, String fieldLabel,
                                  String oldValue, String newValue,
                                  ChangeKind kind, String reason, Long esignId) {
        return repo.save(build(recordType, recordId, recordNumber, fieldKey, fieldLabel,
                oldValue, newValue, kind, LocalDateTime.now(), resolveActor(), reason, esignId));
    }

    // ── Read path ──

    @Transactional(readOnly = true)
    public List<RecordChangeLog> listFor(String recordType, Long recordId) {
        return repo.findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByChangedAtDesc(recordType, recordId);
    }

    @Transactional(readOnly = true)
    public Page<RecordChangeLog> listFor(String recordType, Long recordId, Pageable pageable) {
        return repo.findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByChangedAtDesc(recordType, recordId, pageable);
    }

    @Transactional(readOnly = true)
    public Page<RecordChangeLog> listForUser(Long userId, Pageable pageable) {
        return repo.findAllByChangedByIdAndIsDeletedFalseOrderByChangedAtDesc(userId, pageable);
    }

    // ── Helpers ──

    private RecordChangeLog build(String recordType, Long recordId, String recordNumber,
                                  String fieldKey, String fieldLabel,
                                  String oldValue, String newValue,
                                  ChangeKind kind, LocalDateTime at, Actor actor,
                                  String reason, Long esignId) {
        return RecordChangeLog.builder()
                .recordType(recordType).recordId(recordId).recordNumber(recordNumber)
                .fieldKey(fieldKey).fieldLabel(fieldLabel)
                .oldValue(oldValue).newValue(newValue)
                .changeKind(kind)
                .changedAt(at)
                .changedById(actor.id).changedByName(actor.name)
                .reason(cap(reason != null && !reason.isBlank() ? reason : com.qms.security.esign.SignatureContext.reason(), 400))
                .electronicSigId(esignId)
                .build();
    }

    private static String cap(String s, int n) { return s == null || s.length() <= n ? s : s.substring(0, n); }

    private record Actor(Long id, String name) {}

    private Actor resolveActor() {
        User u = security.currentUser().orElse(null);
        if (u == null) return new Actor(null, null);
        var auth = SecurityContextHolder.getContext().getAuthentication();
        boolean self = auth != null && auth.getPrincipal() instanceof UserPrincipal p && u.getId().equals(p.getId());
        return new Actor(u.getId(), self ? ((UserPrincipal) auth.getPrincipal()).nameOnRecords() : u.getFullName());
    }

    private String toText(Object v) {
        if (v == null) return null;
        return v.toString();
    }

    @SuppressWarnings("unchecked")
    private Map<String, ?> safe(Map<String, ?> m) {
        return m == null ? (Map<String, ?>) (Map) Map.of() : m;
    }
}
