package com.qms.module.qms.transfer.service;

import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.transfer.entity.RecordTransfer;
import com.qms.module.qms.transfer.repository.RecordTransferRepository;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Phase 4 Stage 4 Block #3 — reassign a user's in-flight records to another user.
 *
 * QmsRecord is a @MappedSuperclass, so there is no single qms_records
 * table. Each concrete subtype owns its own table (qms_capa,
 * qms_deviation, qms_change_control, qms_incident, qms_market_complaint).
 * We walk each table in native SQL, limiting the update to non-terminal
 * rows. Everything happens in a single transaction with the audit row.
 *
 * A record belongs to the person it is assigned to; without one, to the
 * person who raised it. Moving it sets the assigned person, who may then
 * do the raiser's steps. The raiser on the record stays as it was.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecordTransferService {

    private static final String OPEN_RECORDS_OF =
            " WHERE (assigned_to_id = :fromId OR (assigned_to_id IS NULL AND raised_by_id = :fromId))"
          + "   AND is_deleted = FALSE"
          + "   AND status NOT IN ('CLOSED','CANCELLED','DEVIATION_SPAWNED','EFFECTIVENESS_VERIFIED','EFFECTIVENESS_FAILED')";

    private static final Map<String, String> TABLES = Map.of(
            "CAPA",             "qms_capa",
            "DEVIATION",        "qms_deviation",
            "CHANGE_CONTROL",   "qms_change_control",
            "INCIDENT",         "qms_incident",
            "MARKET_COMPLAINT", "qms_market_complaint"
    );

    private final RecordTransferRepository transfers;
    private final UserRepository           users;
    private final OrgSecurityService       orgSecurity;
    // Phase 4 Stage 7J — per-record line writer.
    private final com.qms.module.qms.transfer.repository.RecordTransferLineRepository lineRepo;
    private final com.qms.module.audit.service.RecordChangeLogService changeLog;

    @PersistenceContext
    private EntityManager em;

    @Transactional(readOnly = true)
    public List<RecordTransfer> listRecent() {
        return transfers.findTop100ByIsDeletedFalseOrderByExecutedAtDesc();
    }

    @Transactional(readOnly = true)
    public List<RecordTransfer> listForFromUser(Long fromUserId) {
        return transfers.findAllByFromUserIdAndIsDeletedFalseOrderByExecutedAtDesc(fromUserId);
    }

    /**
     * Preview — count how many non-terminal records would move. Side-effect-free.
     */
    @Transactional(readOnly = true)
    public Map<String, Integer> preview(Long fromUserId, String scope) {
        Map<String, Integer> out = new java.util.LinkedHashMap<>();
        for (var e : scopedTables(scope).entrySet()) {
            Number n = (Number) em.createNativeQuery(
                            "SELECT COUNT(*) FROM " + e.getValue() + OPEN_RECORDS_OF)
                    .setParameter("fromId", fromUserId)
                    .getSingleResult();
            out.put(e.getKey(), n == null ? 0 : n.intValue());
        }
        return out;
    }

    @Transactional
    public RecordTransfer execute(Long fromUserId, Long toUserId, String scope, String reason) {
        if (reason == null || reason.isBlank()) {
            throw AppException.badRequest("reason is required.");
        }
        if (fromUserId.equals(toUserId)) {
            throw AppException.badRequest("fromUserId and toUserId must differ.");
        }
        User to = users.findById(toUserId)
                .orElseThrow(() -> AppException.notFound("User", toUserId));
        users.findById(fromUserId)
                .orElseThrow(() -> AppException.notFound("User", fromUserId));
        if (!Boolean.TRUE.equals(to.getIsActive())) {
            throw AppException.badRequest("Target user is not active.");
        }

        String executedBy = orgSecurity.currentUser()
                .map(User::getUsername)
                .orElse("SYSTEM");
        String toName = (to.getFirstName() == null ? "" : to.getFirstName())
                + (to.getLastName() == null ? "" : " " + to.getLastName());
        toName = toName.trim();
        if (toName.isEmpty()) toName = to.getUsername();

        RecordTransfer row = RecordTransfer.builder()
                .fromUserId(fromUserId)
                .toUserId(toUserId)
                .scope(scope == null ? "ALL" : scope)
                .reason(reason)
                .executedAt(LocalDateTime.now())
                .executedBy(executedBy)
                .build();

        // Persist the aggregate row first so lines carry the transfer_id FK.
        RecordTransfer saved = transfers.save(row);

        for (var e : scopedTables(scope).entrySet()) {
            // Phase 4 Stage 7J — capture the candidate rows (id, record_number,
            // previous assignee, previous status) BEFORE the native UPDATE
            // so the per-record audit lines carry a true "before" snapshot.
            var before = fetchCandidates(e.getValue(), fromUserId);
            int n = updateTable(e.getValue(), fromUserId, toUserId, toName);
            switch (e.getKey()) {
                case "CAPA"             -> row.setMovedCapa(n);
                case "DEVIATION"        -> row.setMovedDeviation(n);
                case "CHANGE_CONTROL"   -> row.setMovedChangeControl(n);
                case "INCIDENT"         -> row.setMovedIncident(n);
                case "MARKET_COMPLAINT" -> row.setMovedMarketComplaint(n);
            }
            writeLines(saved.getId(), e.getKey(), before,
                       fromUserId, toUserId, toName, reason);
        }
        transfers.save(row);
        log.info("record-transfer#{} executed: from={} to={} scope={} moved=[capa={}, dev={}, cc={}, inc={}, mc={}]",
                saved.getId(), fromUserId, toUserId, saved.getScope(),
                saved.getMovedCapa(), saved.getMovedDeviation(), saved.getMovedChangeControl(),
                saved.getMovedIncident(), saved.getMovedMarketComplaint());
        return saved;
    }

    /**
     * Phase 4 Stage 7J — read the non-terminal rows that will be moved,
     * BEFORE the UPDATE runs. Returns one map per candidate row with
     * id / record_number / assigned_to_name / status so the subsequent
     * UPDATE result can be reconciled into per-record audit lines.
     *
     * We keep this as a native select because {@link #updateTable} is
     * already native — reusing the same selector logic avoids JPQL
     * drift across the five @MappedSuperclass concrete tables.
     */
    @SuppressWarnings("unchecked")
    private List<Object[]> fetchCandidates(String table, Long fromId) {
        return em.createNativeQuery(
                "SELECT id, record_number, COALESCE(assigned_to_name, raised_by_name), status FROM " + table + OPEN_RECORDS_OF)
            .setParameter("fromId", fromId)
            .getResultList();
    }

    private void writeLines(Long transferId, String recordType,
                             List<Object[]> before,
                             Long fromUserId, Long toUserId, String toName, String reason) {
        LocalDateTime now = LocalDateTime.now();
        for (Object[] r : before) {
            var line = com.qms.module.qms.transfer.entity.RecordTransferLine.builder()
                    .transferId(transferId)
                    .recordType(recordType)
                    .recordId(((Number) r[0]).longValue())
                    .recordNumber(r[1] == null ? null : r[1].toString())
                    .previousAssigneeId(fromUserId)
                    .previousAssigneeName(r[2] == null ? null : r[2].toString())
                    .newAssigneeId(toUserId)
                    .newAssigneeName(toName)
                    .previousStatus(r[3] == null ? null : r[3].toString())
                    .movedAt(now)
                    .build();
            lineRepo.save(line);
            changeLog.logOne(recordType, line.getRecordId(), line.getRecordNumber(), "assignedTo", "Responsible person",
                    line.getPreviousAssigneeName(), toName, com.qms.module.audit.entity.RecordChangeLog.ChangeKind.UPDATE, reason, null);
        }
    }

    @Transactional(readOnly = true)
    public List<com.qms.module.qms.transfer.entity.RecordTransferLine> linesFor(Long transferId) {
        return lineRepo.findAllByTransferIdAndIsDeletedFalseOrderByMovedAtAsc(transferId);
    }

    @Transactional(readOnly = true)
    public List<com.qms.module.qms.transfer.entity.RecordTransferLine> linesForRecord(
            String recordType, Long recordId) {
        return lineRepo.findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByMovedAtDesc(
                recordType, recordId);
    }

    private int updateTable(String table, Long fromId, Long toId, String toName) {
        Query q = em.createNativeQuery(
                "UPDATE " + table
              + "    SET assigned_to_id = :toId,"
              + "        assigned_to_name = :toName,"
              + "        updated_at = NOW()" + OPEN_RECORDS_OF);
        q.setParameter("toId",   toId);
        q.setParameter("toName", toName);
        q.setParameter("fromId", fromId);
        return q.executeUpdate();
    }

    private Map<String, String> scopedTables(String scope) {
        if (scope == null || scope.isBlank() || "ALL".equalsIgnoreCase(scope)) return TABLES;
        String s = scope.toUpperCase();
        if (!TABLES.containsKey(s)) {
            throw AppException.badRequest("Unknown scope: " + scope);
        }
        return Map.of(s, TABLES.get(s));
    }
}
