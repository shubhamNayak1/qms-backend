package com.qms.module.qms.dashboard.service;

import com.qms.common.enums.Priority;
import com.qms.common.enums.QmsStatus;
import com.qms.module.qms.capa.repository.CapaRepository;
import com.qms.module.qms.changecontrol.repository.ChangeControlRepository;
import com.qms.module.qms.complaint.repository.MarketComplaintRepository;
import com.qms.module.qms.dashboard.dto.QmsDashboardResponse;
import com.qms.module.qms.deviation.repository.DeviationRepository;
import com.qms.module.qms.incident.repository.IncidentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aggregates KPI counts from all five QMS sub-module repositories
 * into a single dashboard response.
 *
 * "Active" records = any status that is not CLOSED or CANCELLED.
 * "Pending review" = any PENDING_* status.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class QmsDashboardService {

    private final CapaRepository             capaRepository;
    private final DeviationRepository        deviationRepository;
    private final IncidentRepository         incidentRepository;
    private final ChangeControlRepository    changeControlRepository;
    private final MarketComplaintRepository  complaintRepository;
    private final jakarta.persistence.EntityManager entityManager;

    public QmsDashboardResponse getDashboard() {
        LocalDate today = LocalDate.now();

        // Counts are grouped by status in one query per module, then bucketed
        // so every status lands somewhere: DRAFT/REOPENED = open, CLOSED and
        // the CAPA effectiveness states = closed, every other non-terminal
        // status = pending. The previous hand-picked status lists missed
        // PENDING_REVIEW, PENDING_ATTACHMENTS, PENDING_VERIFICATION_REVIEW
        // and others, so records sitting in those stages showed as 0.
        Map<QmsStatus, Long> capaBy = countsByStatus("Capa");
        Map<QmsStatus, Long> devBy  = countsByStatus("Deviation");
        Map<QmsStatus, Long> incBy  = countsByStatus("Incident");
        Map<QmsStatus, Long> ccBy   = countsByStatus("ChangeControl");
        Map<QmsStatus, Long> mcBy   = countsByStatus("MarketComplaint");

        // ── CAPA ──────────────────────────────────────────────
        long capaDraft       = open(capaBy);
        long capaPending     = pending(capaBy);
        long capaClosed      = closed(capaBy);
        long capaOverdue     = capaRepository.countOverdue(today);
        long capaCritical    = capaRepository.countByPriorityAndIsDeletedFalse(Priority.CRITICAL);

        // ── Deviation ─────────────────────────────────────────
        long devDraft        = open(devBy);
        long devPending      = pending(devBy);
        long devClosed       = closed(devBy);
        long devOverdue      = deviationRepository.countOverdue(today);

        // ── Incident ──────────────────────────────────────────
        long incDraft        = open(incBy);
        long incPending      = pending(incBy);
        long incClosed       = closed(incBy);
        long incOverdue      = incidentRepository.countOverdue(today);
        long incCritical     = incidentRepository.countBySeverityAndIsDeletedFalse("Critical");

        // ── Change Control ────────────────────────────────────
        long ccDraft         = open(ccBy);
        long ccPending       = pending(ccBy);
        long ccClosed        = closed(ccBy);
        long ccOverdue       = changeControlRepository.countOverdue(today);

        // ── Market Complaint ──────────────────────────────────
        long mcDraft         = open(mcBy);
        long mcPending       = pending(mcBy);
        long mcClosed        = closed(mcBy);
        long mcOverdue       = complaintRepository.countOverdue(today);
        long mcReportable    = complaintRepository.countByReportableToAuthorityTrueAndIsDeletedFalse();

        // ── Cross-module aggregates ───────────────────────────
        long totalDraft   = capaDraft   + devDraft   + incDraft   + ccDraft   + mcDraft;
        long totalPending = capaPending + devPending  + incPending + ccPending + mcPending;
        long totalClosed  = capaClosed  + devClosed   + incClosed  + ccClosed  + mcClosed;
        long totalOverdue = capaOverdue + devOverdue  + incOverdue + ccOverdue + mcOverdue;

        Map<String, Long> statusBreakdown = new LinkedHashMap<>();
        statusBreakdown.put("DRAFT",           totalDraft);
        statusBreakdown.put("PENDING_REVIEW",  totalPending);
        statusBreakdown.put("CLOSED",          totalClosed);
        statusBreakdown.put("CANCELLED",
                get(capaBy, QmsStatus.CANCELLED) + get(devBy, QmsStatus.CANCELLED)
              + get(incBy, QmsStatus.CANCELLED) + get(ccBy, QmsStatus.CANCELLED)
              + get(mcBy, QmsStatus.CANCELLED));
        statusBreakdown.put("REJECTED",
                get(capaBy, QmsStatus.REJECTED) + get(devBy, QmsStatus.REJECTED)
              + get(incBy, QmsStatus.REJECTED) + get(ccBy, QmsStatus.REJECTED)
              + get(mcBy, QmsStatus.REJECTED));

        Map<String, Long> priorityBreakdown = new LinkedHashMap<>();
        for (Priority p : Priority.values()) {
            priorityBreakdown.put(p.name(), capaRepository.countByPriorityAndIsDeletedFalse(p));
        }

        return QmsDashboardResponse.builder()
                .generatedAt(LocalDateTime.now())
                // CAPA
                .capaOpen(capaDraft).capaInProgress(capaPending)
                .capaPendingApproval(capaPending).capaClosed(capaClosed)
                .capaOverdue(capaOverdue).capaCritical(capaCritical)
                // Deviation
                .deviationOpen(devDraft).deviationInProgress(devPending)
                .deviationClosed(devClosed).deviationOverdue(devOverdue)
                // Incident
                .incidentOpen(incDraft).incidentInProgress(incPending)
                .incidentClosed(incClosed).incidentOverdue(incOverdue)
                .incidentCriticalSeverity(incCritical)
                // Change Control
                .changeControlOpen(ccDraft).changeControlPendingApproval(ccPending)
                .changeControlClosed(ccClosed).changeControlOverdue(ccOverdue)
                // Complaint
                .complaintOpen(mcDraft).complaintInProgress(mcPending)
                .complaintClosed(mcClosed).complaintOverdue(mcOverdue)
                .complaintReportableToAuthority(mcReportable)
                // Aggregates
                .totalOpenRecords(totalDraft + totalPending)
                .totalOverdueRecords(totalOverdue)
                .statusBreakdown(statusBreakdown)
                .priorityBreakdown(priorityBreakdown)
                .build();
    }
    // ── Status bucketing ──────────────────────────────────────

    private static final java.util.Set<QmsStatus> OPEN_STATUSES =
            java.util.EnumSet.of(QmsStatus.DRAFT, QmsStatus.REOPENED);
    private static final java.util.Set<QmsStatus> CLOSED_STATUSES =
            java.util.EnumSet.of(QmsStatus.CLOSED, QmsStatus.EFFECTIVENESS_PENDING,
                    QmsStatus.EFFECTIVENESS_REVIEW, QmsStatus.EFFECTIVENESS_VERIFIED, QmsStatus.EFFECTIVENESS_FAILED);
    private static final java.util.Set<QmsStatus> TERMINAL_OTHER =
            java.util.EnumSet.of(QmsStatus.CANCELLED, QmsStatus.REJECTED,
                    QmsStatus.DEVIATION_SPAWNED);

    /** One GROUP BY query per module entity (JPQL entity name, not table). */
    private Map<QmsStatus, Long> countsByStatus(String entityName) {
        Map<QmsStatus, Long> out = new java.util.EnumMap<>(QmsStatus.class);
        List<Object[]> rows = entityManager.createQuery(
                "select r.status, count(r) from " + entityName
                        + " r where r.isDeleted = false group by r.status", Object[].class)
                .getResultList();
        for (Object[] row : rows) {
            if (row[0] instanceof QmsStatus st) out.put(st, ((Number) row[1]).longValue());
        }
        return out;
    }

    private static long get(Map<QmsStatus, Long> m, QmsStatus s) {
        return m.getOrDefault(s, 0L);
    }

    private static long open(Map<QmsStatus, Long> m) {
        return OPEN_STATUSES.stream().mapToLong(s -> get(m, s)).sum();
    }

    private static long closed(Map<QmsStatus, Long> m) {
        return CLOSED_STATUSES.stream().mapToLong(s -> get(m, s)).sum();
    }

    private static long pending(Map<QmsStatus, Long> m) {
        return m.entrySet().stream()
                .filter(e -> !OPEN_STATUSES.contains(e.getKey())
                          && !CLOSED_STATUSES.contains(e.getKey())
                          && !TERMINAL_OTHER.contains(e.getKey()))
                .mapToLong(Map.Entry::getValue).sum();
    }
}
