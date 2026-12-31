package com.qms.module.audit.review;

import com.qms.common.enums.*;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.audit.entity.AuditLog;
import com.qms.module.audit.repository.AuditLogRepository;
import com.qms.module.audit.repository.AuditLogSpecification;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import com.qms.security.UserPrincipal;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/** Signs that the audit trail of a period was reviewed. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TrailReviewService {

    private final TrailReviewRepository reviews;
    private final AuditLogRepository    logs;
    private final UserRepository        users;

    public record Sign(@NotNull(message = "Choose the first day") LocalDate from, @NotNull(message = "Choose the last day") LocalDate to,
                       AuditModule module, AuditAction action, @Size(max = 100) String username,
                       @NotNull(message = "Choose the result") TrailReview.Result result,
                       @NotBlank(message = "Write what you checked") @Size(max = 2000, message = "The remark can have up to 2000 characters") String remark) {}

    public List<TrailReview> all() { return reviews.findTop500ByOrderByIdDesc(); }

    @Audited(action = AuditAction.APPROVE, module = AuditModule.SYSTEM, entityType = "AuditTrailReview", captureNewValue = false)
    @Transactional
    public TrailReview sign(Sign req) {
        if (req.to().isBefore(req.from())) throw AppException.badRequest("The last day is before the first day.");
        if (req.to().isAfter(LocalDate.now(ZoneIds.app()))) throw AppException.badRequest("The last day can't be in the future.");
        String username = req.username() == null || req.username().isBlank() ? null : req.username().trim();
        long entries = logs.count(matching(req, username, null));
        if (entries == 0) throw AppException.badRequest("There is no entry in this period, so there is nothing to sign.");
        Long last = logs.findAll(matching(req, username, null), PageRequest.of(0, 1, Sort.by("id").descending())).getContent().get(0).getId();
        Long me = SecurityContextHolder.getContext().getAuthentication().getPrincipal() instanceof UserPrincipal p ? p.getId() : null;
        String name = users.findById(me).map(TrailReviewService::nameOf).orElseThrow(() -> AppException.forbidden("Sign in again."));
        TrailReview r = reviews.save(TrailReview.builder().from(req.from()).to(req.to()).module(req.module()).action(req.action()).username(username)
                .entries(entries).failedEntries(logs.count(matching(req, username, AuditOutcome.FAILURE))).lastEntryId(last)
                .result(req.result()).remark(req.remark().trim()).reviewedById(me).reviewedByName(name).reviewedAt(ZoneIds.nowApp()).build());
        AuditContextHolder.set(AuditContext.builder().entityId(r.getId()).description("Audit trail reviewed from " + r.getFrom() + " to " + r.getTo() + ", "
                + (r.getModule() == null ? "all areas" : r.getModule()) + (r.getAction() == null ? "" : ", " + r.getAction()) + (username == null ? "" : ", user " + username) + ": " + entries + " entries, "
                + (r.getResult() == TrailReview.Result.FINDINGS ? "with findings" : "no findings") + ". " + r.getRemark()).build());
        return r;
    }

    /** The same rows the audit trail shows for these filters. */
    private static Specification<AuditLog> matching(Sign s, String username, AuditOutcome outcome) {
        return AuditLogSpecification.filter(null, username, s.action(), s.module(), null, null, outcome, null,
                ZoneIds.toServer(s.from().atStartOfDay()), ZoneIds.toServer(s.to().plusDays(1).atStartOfDay().minusNanos(1000)), null);
    }

    private static String nameOf(User u) { return u.getFullName() == null || u.getFullName().isBlank() ? u.getUsername() : u.getFullName(); }
}
