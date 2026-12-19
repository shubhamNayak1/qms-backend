package com.qms.module.dms.overview;

import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentApproval;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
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
 * Role rules mirror DocumentController: approvers = SUPER_ADMIN, QA_MANAGER or
 * QA head; managers (may upload / submit / publish) add DOC_CONTROLLER.
 */
@Service
@RequiredArgsConstructor
public class DmsOverviewService {

    private final DocumentRepository documentRepository;
    private final OrgSecurityService orgSecurity;
    private final DocumentAccessService accessService;

    @Value("${dms.versioning.warning-days:30}")
    private int warningDays;

    @Transactional(readOnly = true)
    public Map<String, Object> overview() {
        LocalDate today = LocalDate.now();
        Optional<User> meOpt = orgSecurity.currentUser();
        Long myId = meOpt.map(User::getId).orElse(-1L);
        Set<String> roles = roles();
        boolean qaHead = orgSecurity.isCurrentUserQaHead();
        boolean canApprove = roles.contains("ROLE_SUPER_ADMIN") || roles.contains("ROLE_QA_MANAGER") || qaHead;
        boolean canManage = canApprove || roles.contains("ROLE_DOC_CONTROLLER");

        // Every list and count below is built from documents the caller may read.
        DocumentAccessService.Viewer viewer = accessService.currentViewer();
        List<Document> all = documentRepository.findAll(accessService.readableSpec(viewer)).stream()
                .filter(d -> !Boolean.TRUE.equals(d.getIsDeleted()))
                .toList();
        List<Document> effective = all.stream().filter(d -> d.getStatus() == DocumentStatus.EFFECTIVE).toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("canManage", canManage);
        out.put("canApprove", canApprove);
        out.put("warningDays", warningDays);

        // ── Library (everyone) ──────────────────────────────────
        out.put("effectiveCount", effective.size());
        out.put("effectiveByCategory", effective.stream()
                .collect(Collectors.groupingBy(d -> d.getCategory().name(), TreeMap::new, Collectors.counting())));
        out.put("effectiveByDepartment", effective.stream()
                .collect(Collectors.groupingBy(d -> Optional.ofNullable(d.getDepartment()).orElse("All"),
                        TreeMap::new, Collectors.counting())));
        out.put("recentlyEffective", effective.stream()
                .filter(d -> d.getEffectiveDate() != null && !d.getEffectiveDate().isBefore(today.minusDays(60)))
                .sorted(Comparator.comparing(Document::getEffectiveDate).reversed())
                .limit(6).map(d -> item(d, today)).toList());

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
        List<Map<String, Object>> awaitingMyReview = !canApprove ? List.of() : all.stream()
                .filter(d -> d.getStatus() == DocumentStatus.UNDER_REVIEW)
                .filter(d -> !alreadyDecidedThisCycle(d, myId))
                .sorted(Comparator.comparing(Document::getUpdatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(d -> item(d, today)).toList();
        out.put("awaitingMyReview", awaitingMyReview);

        if (canManage) {
            out.put("toPublish", all.stream().filter(d -> d.getStatus() == DocumentStatus.APPROVED)
                    .sorted(Comparator.comparing(Document::getApprovedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                    .map(d -> item(d, today)).toList());
            out.put("drafts", all.stream()
                    .filter(d -> d.getStatus() == DocumentStatus.DRAFT || d.getStatus() == DocumentStatus.REJECTED)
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

    private static boolean alreadyDecidedThisCycle(Document d, Long myId) {
        int cycle = d.getApprovals().stream().mapToInt(DocumentApproval::getReviewCycle).max().orElse(1);
        return d.getApprovals().stream()
                .anyMatch(a -> a.getReviewCycle() == cycle && myId.equals(a.getApproverId())
                        && a.getDecision() != DocumentStatus.UNDER_REVIEW);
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
        m.put("category", d.getCategory() != null ? d.getCategory().name() : null);
        m.put("status", d.getStatus().name());
        m.put("department", d.getDepartment());
        m.put("ownerName", d.getOwnerName());
        m.put("effectiveDate", d.getEffectiveDate());
        m.put("reviewDate", d.getReviewDate());
        m.put("expiryDate", d.getExpiryDate());
        m.put("rejectionReason", d.getRejectionReason());
        if (d.getReviewDate() != null) m.put("reviewDaysLeft", ChronoUnit.DAYS.between(today, d.getReviewDate()));
        if (d.getExpiryDate() != null) m.put("expiryDaysLeft", ChronoUnit.DAYS.between(today, d.getExpiryDate()));
        LocalDateTime since = switch (d.getStatus()) {
            case UNDER_REVIEW -> d.getUpdatedAt();
            case APPROVED -> d.getApprovedAt();
            default -> d.getCreatedAt();
        };
        if (since != null) m.put("waitingDays", ChronoUnit.DAYS.between(since.toLocalDate(), today));
        return m;
    }

    private static Set<String> roles() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return Set.of();
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
    }
}
