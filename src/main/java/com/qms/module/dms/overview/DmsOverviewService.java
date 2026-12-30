package com.qms.module.dms.overview;

import com.qms.module.dms.access.DmsAccess;
import com.qms.module.dms.access.DmsAction;
import com.qms.module.dms.copy.*;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.access.DmsPeople;
import com.qms.module.dms.enums.ApprovalStep;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.dms.workflow.DocumentWorkflowService;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import com.qms.module.dms.change.ChangeService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * One call behind the redesigned Documents page. It answers, for the signed-in
 * person, "what needs me?" and, for document control / QA, "is the document
 * set healthy?" (reviews overdue, approvals waiting, expiring documents).
 *
 * Which parts a person gets follows their DMS permissions (DmsAccess).
 */
@Service
@RequiredArgsConstructor
public class DmsOverviewService {

    private final DocumentRepository documentRepository;
    private final OrgSecurityService orgSecurity;
    private final DmsAccess permissions;
    private final DocumentAccessService accessService;
    private final DocumentCopyRepository copies;
    private final DmsSettingsRepository settings;
    private final DmsPeople people;
    private final ChangeService changes;
    private final com.qms.module.dms.reading.ReadingService reading;
    private final com.qms.module.dms.place.PlaceRepository places;

    @Value("${dms.versioning.warning-days:30}")
    private int warningDays;

    @Transactional(readOnly = true)
    public Map<String, Object> overview() {
        LocalDate today = LocalDate.now();
        Optional<User> meOpt = orgSecurity.currentUser();
        Long myId = meOpt.map(User::getId).orElse(-1L);
        boolean canApprove = permissions.has(DmsAction.APPROVE);
        boolean canCheck = permissions.has(DmsAction.CHECK);
        Set<Long> actingFor = people.actingFor(meOpt.map(User::getId).orElse(null));
        boolean canPublish = permissions.has(DmsAction.PUBLISH);
        boolean canUpload = permissions.has(DmsAction.UPLOAD);
        boolean viewAll = permissions.has(DmsAction.VIEW_ALL);
        // Anyone with work to do on documents gets the control desk.
        boolean canManage = viewAll || canApprove || canCheck || canPublish || canUpload || permissions.has(DmsAction.UPDATE);

        // Every list and count below is built from documents the caller may read.
        DocumentAccessService.Viewer viewer = accessService.currentViewer();
        List<Document> all = documentRepository.findAll(accessService.readableSpec(viewer)).stream()
                .filter(d -> !Boolean.TRUE.equals(d.getIsDeleted()))
                .toList();
        List<Document> effective = all.stream().filter(d -> d.getStatus() == DocumentStatus.EFFECTIVE).toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("canManage", canManage);
        out.put("canApprove", canApprove || canCheck);
        out.put("canPublish", canPublish);
        out.put("canUpload", canUpload);
        out.put("canSearchByOwner", canUpload || permissions.has(DmsAction.UPDATE) || permissions.has(DmsAction.ISSUE_COPY));
        out.put("canChooseOwner", permissions.has(DmsAction.UPDATE));
        if (permissions.has(DmsAction.UPDATE)) {
            Set<Long> active = people.active().stream().map(User::getId).collect(Collectors.toSet());
            out.put("withoutOwner", all.stream().filter(d -> !d.isTerminal() && (d.getOwnerId() == null || !active.contains(d.getOwnerId())))
                    .map(Document::getDocNumber).distinct().count());
        }
        out.put("changesToDo", changes.toDo().size());
        out.put("canAskForChange", permissions.has(DmsAction.VIEW) || viewAll);
        out.put("canReserveNumbers", canUpload);
        out.put("seesNumbers", canUpload || viewAll || permissions.has(DmsAction.UPDATE) || permissions.has(DmsAction.NUMBERING));
        out.put("canDownload", permissions.has(DmsAction.DOWNLOAD));
        out.put("viewAll", viewAll);
        out.put("canIssueCopies", permissions.has(DmsAction.ISSUE_COPY));
        out.put("copyRegister", viewAll || permissions.has(DmsAction.ISSUE_COPY));
        List<DocumentCopy> myCopies = copies.findByCustodianIdOrderByIdDesc(myId);
        out.put("myCopies", myCopies.size());
        out.put("myCopiesToDo", myCopies.stream().filter(c -> c.getStatus() == CopyStatus.RECALLED
                || (c.getStatus() == CopyStatus.ISSUED && c.getReceivedAt() == null)).count());
        out.put("warningDays", warningDays);

        // ── What this person must read ──────────────────────────
        Map<Long, LocalDate> toRead = reading.openOf(myId).stream().collect(Collectors.toMap(r -> r.getDocumentId(), r -> r.getDueOn()));
        out.put("toRead", effective.stream().filter(d -> toRead.containsKey(d.getId())).sorted(Comparator.comparing(d -> toRead.get(d.getId()))).map(d -> {
            Map<String, Object> m = item(d, today);
            m.put("readDueOn", toRead.get(d.getId()));
            m.put("readDaysLeft", ChronoUnit.DAYS.between(today, toRead.get(d.getId())));
            return m;
        }).toList());
        out.put("canManagePlaces", permissions.has(DmsAction.ISSUE_COPY));
        out.put("places", places.count());

        // ── Library (everyone) ──────────────────────────────────
        out.put("effectiveCount", effective.size());
        out.put("effectiveByCategory", effective.stream()
                .collect(Collectors.groupingBy(d -> d.getCategory(), TreeMap::new, Collectors.counting())));
        out.put("effectiveByDepartment", effective.stream()
                .collect(Collectors.groupingBy(d -> Optional.ofNullable(d.getDepartment()).orElse("All"),
                        TreeMap::new, Collectors.counting())));
        out.put("recentlyEffective", effective.stream()
                .filter(d -> d.getEffectiveDate() != null && !d.getEffectiveDate().isBefore(today.minusDays(60)))
                .sorted(Comparator.comparing(Document::getEffectiveDate).reversed())
                .limit(6).map(d -> {
                    Map<String, Object> m = item(d, today);
                    m.put("downloadOff", settings.current().downloadOff(d));
                    return m;
                }).toList());

        // ── Documents I own (everyone; HODs typically own their dept's SOPs).
        //    The owner is accountable for periodic review; the author counts
        //    only when no owner is set. ──
        List<Document> mine = all.stream()
                .filter(d -> d.getOwnerId() != null ? myId.equals(d.getOwnerId()) : myId.equals(d.getAuthorId()))
                .filter(d -> d.getStatus() != DocumentStatus.OBSOLETE && d.getStatus() != DocumentStatus.SUPERSEDED
                        && d.getStatus() != DocumentStatus.WITHDRAWN)
                .toList();
        out.put("myDocuments", mine.stream()
                .sorted(Comparator.comparing((Document d) -> reviewSortKey(d, today)))
                .map(d -> item(d, today)).toList());
        out.put("myReviewDueCount", mine.stream()
                .filter(d -> d.getStatus() == DocumentStatus.EFFECTIVE && d.getReviewDate() != null
                        && !d.getReviewDate().isAfter(today.plusDays(warningDays)))
                .count());

        // ── Work queues ─────────────────────────────────────────
        List<Map<String, Object>> awaitingMyReview = !canApprove && !canCheck ? List.of() : all.stream()
                .filter(d -> d.getStatus() == DocumentStatus.UNDER_REVIEW)
                .filter(d -> d.currentStep() == ApprovalStep.REVIEW ? canCheck : canApprove)
                .filter(d -> DocumentWorkflowService.isAsked(d, actingFor) && !DocumentWorkflowService.hasApproved(d, myId))
                .filter(d -> !DocumentWorkflowService.isAuthor(d, myId, meOpt.map(User::getUsername).orElse(null)))
                .sorted(Comparator.comparing(DmsOverviewService::submittedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(d -> item(d, today)).toList();
        out.put("awaitingMyReview", awaitingMyReview);

        if (canManage) {
            out.put("toPublish", !canPublish ? List.of() : all.stream().filter(d -> d.getStatus() == DocumentStatus.APPROVED && !d.isScheduled())
                    .sorted(Comparator.comparing(Document::getApprovedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                    .map(d -> item(d, today)).toList());
            out.put("scheduled", all.stream().filter(Document::isScheduled)
                    .sorted(Comparator.comparing(Document::getEffectiveDate, Comparator.nullsLast(Comparator.naturalOrder())))
                    .map(d -> item(d, today)).toList());
            // A returned version is done with once its corrected version is uploaded.
            Set<Long> corrected = all.stream()
                    .filter(d -> d.getStatus() != DocumentStatus.WITHDRAWN && d.getParentId() != null)
                    .map(Document::getParentId).collect(Collectors.toSet());
            out.put("drafts", all.stream()
                    .filter(d -> d.getStatus() == DocumentStatus.DRAFT
                            || (d.getStatus() == DocumentStatus.REJECTED && !corrected.contains(d.getId())))
                    .sorted(Comparator.comparing(Document::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .map(d -> item(d, today)).toList());
            out.put("inReviewCount", all.stream().filter(d -> d.getStatus() == DocumentStatus.UNDER_REVIEW).count());
            out.put("periodicReview", effective.stream()
                    .filter(d -> d.getReviewDate() != null && !d.getReviewDate().isAfter(today.plusDays(90)))
                    .sorted(Comparator.comparing(Document::getReviewDate))
                    .map(d -> item(d, today)).toList());
            out.put("reviewOverdueCount", effective.stream()
                    .filter(d -> d.getReviewDate() != null && d.getReviewDate().isBefore(today)).count());
            out.put("reviewDueSoonCount", effective.stream()
                    .filter(d -> d.getReviewDate() != null && !d.getReviewDate().isBefore(today)
                            && !d.getReviewDate().isAfter(today.plusDays(warningDays))).count());
            out.put("expiring", effective.stream()
                    .filter(d -> d.getExpiryDate() != null && !d.getExpiryDate().isAfter(today.plusDays(warningDays)))
                    .sorted(Comparator.comparing(Document::getExpiryDate))
                    .map(d -> item(d, today)).toList());
            // How current is the document set: time since each effective
            // document's last revision. Old revisions are an audit risk.
            LinkedHashMap<String, Long> age = new LinkedHashMap<>();
            age.put("Under 1 year", 0L); age.put("1–2 years", 0L); age.put("2–3 years", 0L); age.put("Over 3 years", 0L);
            effective.stream().filter(d -> d.getEffectiveDate() != null).forEach(d -> {
                long months = ChronoUnit.MONTHS.between(d.getEffectiveDate(), today);
                String k = months < 12 ? "Under 1 year" : months < 24 ? "1–2 years" : months < 36 ? "2–3 years" : "Over 3 years";
                age.merge(k, 1L, Long::sum);
            });
            out.put("revisionAge", age);
        }
        return out;
    }

    /** Documents submitted before this was stored: when they last changed. */
    private static LocalDateTime submittedAt(Document d) {
        return d.getSubmittedAt() != null ? d.getSubmittedAt() : d.getUpdatedAt();
    }

    /** Overdue reviews first, then soonest review, then everything else. */
    private static long reviewSortKey(Document d, LocalDate today) {
        if (d.getStatus() != DocumentStatus.EFFECTIVE) return -100_000;   // work in progress on top
        return d.getReviewDate() == null ? Long.MAX_VALUE : ChronoUnit.DAYS.between(today, d.getReviewDate());
    }

    private static Map<String, Object> item(Document d, LocalDate today) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("docNumber", d.getDocNumber());
        m.put("version", d.getVersion());
        m.put("title", d.getTitle());
        m.put("category", d.getCategory());
        m.put("status", d.getStatus().name());
        m.put("scheduled", d.isScheduled());
        m.put("department", d.getDepartment());
        m.put("ownerName", d.getOwnerName());
        m.put("effectiveDate", d.getEffectiveDate());
        m.put("reviewDate", d.getReviewDate());
        m.put("expiryDate", d.getExpiryDate());
        if (d.getStatus() == DocumentStatus.UNDER_REVIEW) {
            m.put("step", d.currentStep());
            if (d.getStepDueOn() != null) m.put("stepDaysLeft", ChronoUnit.DAYS.between(today, d.getStepDueOn()));
        }
        m.put("rejectionReason", d.getRejectionReason());
        if (d.getReviewDate() != null) m.put("reviewDaysLeft", ChronoUnit.DAYS.between(today, d.getReviewDate()));
        if (d.getExpiryDate() != null) m.put("expiryDaysLeft", ChronoUnit.DAYS.between(today, d.getExpiryDate()));
        LocalDateTime since = switch (d.getStatus()) {
            case UNDER_REVIEW -> submittedAt(d);
            case APPROVED -> d.getApprovedAt();
            default -> d.getCreatedAt();
        };
        if (since != null) m.put("waitingDays", ChronoUnit.DAYS.between(since.toLocalDate(), today));
        return m;
    }
}
