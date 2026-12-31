package com.qms.module.security.accessreview.service;

import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.security.accessreview.entity.AccessReviewCycle;
import com.qms.module.security.accessreview.entity.AccessReviewCycle.Status;
import com.qms.module.security.accessreview.entity.AccessReviewLine;
import com.qms.module.security.accessreview.entity.AccessReviewLine.Verdict;
import com.qms.module.security.accessreview.repository.AccessReviewCycleRepository;
import com.qms.module.security.accessreview.repository.AccessReviewLineRepository;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.RoleRepository;
import com.qms.module.user.repository.UserRepository;
import com.qms.module.user.service.UserService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Phase 4 Stage 4 Block #5 — Periodic Access Review.
 *
 * Admin opens a cycle; the service materialises one line per (user, role)
 * in scope. Reviewers attest each line APPROVED / REVOKE / MODIFY with a
 * free-text comment. REVOKE takes the role away at once; MODIFY changes nothing
 * by itself, an administrator makes the change under Users. Closing a cycle
 * marks it CLOSED and returns summary counts.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccessReviewService {

    private final AccessReviewCycleRepository cycles;
    private final AccessReviewLineRepository  lines;
    private final UserRepository              users;
    private final OrgSecurityService          orgSecurity;
    private final UserService                 userService;
    private final RoleRepository              roles;
    // Phase 4 Stage 7H — parses scope JSON for the line generator.
    private final ObjectMapper                mapper;

    /** Roles that may decide any line, as on the endpoint. */
    private static final Set<String> REVIEWERS = Set.of("SUPER_ADMIN", "ADMIN", "QA_MANAGER");

    private static final TypeReference<List<Long>> LONG_LIST = new TypeReference<>() {};

    // Cycle CRUD ────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<AccessReviewCycle> listCycles() {
        return cycles.findAllByIsDeletedFalseOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public AccessReviewCycle getCycle(Long id) {
        return cycles.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("AccessReviewCycle", id));
    }

    @Transactional
    public AccessReviewCycle createCycle(AccessReviewCycle req) {
        if (req.getCode() == null || req.getTitle() == null) {
            throw AppException.badRequest("code and title are required.");
        }
        if (cycles.findByCodeAndIsDeletedFalse(req.getCode()).isPresent()) {
            throw AppException.badRequest("Cycle code already exists: " + req.getCode());
        }
        req.setId(null);
        req.setStatus(Status.DRAFT);
        return cycles.save(req);
    }

    // Open / generate lines ────────────────────────────────────

    @Transactional
    public AccessReviewCycle openCycle(Long cycleId) {
        AccessReviewCycle c = getCycle(cycleId);
        if (c.getStatus() != Status.DRAFT) {
            throw AppException.badRequest("Only DRAFT cycles can be opened.");
        }

        // Phase 4 Stage 7H — honour the stored scope JSON.
        //
        // scope_site_ids_json  — restricts to users whose primary site is in
        //                        the list. Empty / null → every site.
        // scope_role_ids_json  — restricts to the listed role ids. Empty /
        //                        null → every role the user holds.
        // Both filters are inclusive AND: a user × role line is created only
        // when the user's primary site is in the site set (or site set is
        // empty) AND the role is in the role set (or role set is empty).
        Set<Long> siteFilter = parseIdSet(c.getScopeSiteIdsJson());
        Set<Long> roleFilter = parseIdSet(c.getScopeRoleIdsJson());

        int generated = 0;
        for (User u : users.findAll()) {
            if (!Boolean.TRUE.equals(u.getIsActive())) continue;
            if (Boolean.TRUE.equals(u.getIsSystem())) continue;   // BaserasTech support: switched off and on, not reviewed
            if (!siteFilter.isEmpty()
                    && (u.getPrimarySiteId() == null
                        || !siteFilter.contains(u.getPrimarySiteId()))) {
                continue;
            }
            for (Role r : u.getRoles()) {
                if (!roleFilter.isEmpty() && !roleFilter.contains(r.getId())) continue;
                AccessReviewLine line = AccessReviewLine.builder()
                        .cycleId(cycleId)
                        .userId(u.getId())
                        .roleId(r.getId())
                        .verdict(Verdict.PENDING)
                        .build();
                lines.save(line);
                generated++;
            }
        }
        c.setStatus(Status.OPEN);
        c.setOpenedAt(LocalDateTime.now());
        log.info("access-review cycle#{} opened — {} lines generated (siteFilter={}, roleFilter={})",
                c.getId(), generated, siteFilter, roleFilter);
        return cycles.save(c);
    }

    /**
     * Phase 4 Stage 7H — parse one of the scope JSON columns into a Set.
     *
     * Accepts a JSON array of numbers ({@code [1, 2, 3]}) or null/blank
     * for "no filter". A malformed value logs a warning and returns an
     * empty set — opening a cycle should not break on bad admin input.
     */
    private Set<Long> parseIdSet(String json) {
        if (json == null || json.isBlank()) return java.util.Collections.emptySet();
        try {
            List<Long> ids = mapper.readValue(json, LONG_LIST);
            return ids == null ? java.util.Collections.emptySet() : new HashSet<>(ids);
        } catch (Exception e) {
            log.warn("Could not parse access-review scope JSON [{}]: {}", json, e.getMessage());
            return java.util.Collections.emptySet();
        }
    }

    @Transactional
    public AccessReviewCycle closeCycle(Long cycleId) {
        AccessReviewCycle c = getCycle(cycleId);
        if (c.getStatus() != Status.OPEN) {
            throw AppException.badRequest("Only OPEN cycles can be closed.");
        }
        c.setStatus(Status.CLOSED);
        c.setClosedAt(LocalDateTime.now());
        return cycles.save(c);
    }

    // Lines ────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<AccessReviewLine> linesFor(Long cycleId) {
        return withNames(lines.findAllByCycleIdAndIsDeletedFalseOrderByUserIdAsc(cycleId));
    }

    @Transactional(readOnly = true)
    public List<AccessReviewLine> waitingFor(User me) {
        boolean reviewer = me.getRoles().stream().anyMatch(r -> REVIEWERS.contains(r.getName()));
        return withNames(lines.findWaitingFor(me.getId(), reviewer));
    }

    private List<AccessReviewLine> withNames(List<AccessReviewLine> found) {
        Map<Long, User> people = users.findAllById(found.stream().map(AccessReviewLine::getUserId).distinct().toList())
                .stream().collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, String> roleNames = roles.findAllById(found.stream().map(AccessReviewLine::getRoleId).distinct().toList())
                .stream().collect(Collectors.toMap(Role::getId, r -> r.getDisplayName() == null ? r.getName() : r.getDisplayName()));
        Map<Long, String> codes = cycles.findAllById(found.stream().map(AccessReviewLine::getCycleId).distinct().toList())
                .stream().collect(Collectors.toMap(AccessReviewCycle::getId, AccessReviewCycle::getCode));
        for (AccessReviewLine l : found) {
            User u = people.get(l.getUserId());
            l.setCycleCode(codes.get(l.getCycleId()));
            l.setRoleName(roleNames.get(l.getRoleId()));
            if (u == null) continue;
            l.setUserName(u.getFullName().isBlank() ? u.getUsername() : u.getFullName());
            l.setRoleHeld(u.getRoles().stream().anyMatch(r -> r.getId().equals(l.getRoleId())));
        }
        return found;
    }

    @Transactional
    public AccessReviewLine attest(Long lineId, Verdict verdict, String comment) {
        if (verdict == null || verdict == Verdict.PENDING) {
            throw AppException.badRequest("verdict must be APPROVED, REVOKE or MODIFY.");
        }
        AccessReviewLine line = lines.findByIdAndIsDeletedFalse(lineId)
                .orElseThrow(() -> AppException.notFound("AccessReviewLine", lineId));

        AccessReviewCycle c = getCycle(line.getCycleId());
        if (c.getStatus() != Status.OPEN) {
            throw AppException.badRequest("Cycle is not OPEN — cannot attest.");
        }
        if (line.getVerdict() != Verdict.PENDING) {
            throw AppException.badRequest("This line is already decided.");
        }
        Long me = orgSecurity.currentUser().map(User::getId)
                .orElseThrow(() -> AppException.forbidden("Not authenticated."));
        if (me.equals(line.getUserId()))
            throw AppException.forbidden("Somebody else must review your own access.");
        if (verdict == Verdict.REVOKE) {
            userService.removeRole(line.getUserId(), line.getRoleId(),
                    "access review " + c.getCode() + (comment == null || comment.isBlank() ? "" : ", " + comment.trim()));
        }
        line.setReviewerId(me);
        line.setVerdict(verdict);
        line.setComment(comment);
        line.setReviewedAt(LocalDateTime.now());
        return lines.save(line);
    }

    /** Whether a line was given to the signed-in person to decide. */
    @Transactional(readOnly = true)
    public boolean isReviewerOf(Long lineId) {
        return orgSecurity.currentUser().map(User::getId)
                .flatMap(me -> lines.findByIdAndIsDeletedFalse(lineId).filter(l -> me.equals(l.getReviewerId()))).isPresent();
    }

    @Transactional(readOnly = true)
    public Map<String, Long> summary(Long cycleId) {
        return Map.of(
                "total",     lines.countByCycleIdAndIsDeletedFalse(cycleId),
                "pending",   lines.countByCycleIdAndVerdictAndIsDeletedFalse(cycleId, Verdict.PENDING),
                "approved",  lines.countByCycleIdAndVerdictAndIsDeletedFalse(cycleId, Verdict.APPROVED),
                "revoke",    lines.countByCycleIdAndVerdictAndIsDeletedFalse(cycleId, Verdict.REVOKE),
                "modify",    lines.countByCycleIdAndVerdictAndIsDeletedFalse(cycleId, Verdict.MODIFY)
        );
    }
}
