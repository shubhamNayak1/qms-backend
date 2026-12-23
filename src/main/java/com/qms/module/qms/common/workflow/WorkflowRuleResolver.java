package com.qms.module.qms.common.workflow;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.admin.workflow.service.WorkflowDesignerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Phase 4 Stage 2 — single point where the engine asks "is this
 * transition allowed?".
 *
 * Precedence:
 *   1. If an ACTIVE WorkflowDefinition exists for the record type
 *      (Phase 3 #16 designer store), its transitions are the
 *      source of truth. The admin-authored rows are returned as
 *      the allowed set, their role_gate is enforced, and their
 *      require_esign flag is surfaced to callers.
 *   2. Otherwise, fall back to the hard-coded per-module graph
 *      in {@link WorkflowTransition} (unchanged from before this
 *      stage).
 *
 * Position gates ({@link WorkflowPosition}) and side-effect
 * guards (dept-comment completion, 30/45-day SLA, dept-attachment
 * approval, verification fields) continue to run on top of the
 * resolver's answer — they are policy enforced by the engine
 * itself and intentionally not re-authored in the store.
 *
 * {@link #effectiveSource(QmsRecordType, QmsStatus)} returns STORE
 * or HARDCODED for inspection endpoints, so the admin UI can tell
 * the user which rules are being applied.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowRuleResolver {

    public enum Source { STORE, HARDCODED }

    /** Never the result of "Approve" unless the action label says so. */
    private static final Set<QmsStatus> NOT_FORWARD = EnumSet.of(
            QmsStatus.DRAFT, QmsStatus.REJECTED, QmsStatus.CANCELLED, QmsStatus.REOPENED);

    private final WorkflowDesignerService designer;

    // ── Rule lookups ──

    public boolean isAllowed(QmsRecordType type, QmsStatus from, QmsStatus to) {
        var store = fetchStoreTransitions(type, from);
        if (!store.isEmpty()) {
            return store.stream().anyMatch(t -> matchesStatus(t.getToStatus(), to));
        }
        return WorkflowTransition.isAllowed(type, from, to);
    }

    public Set<QmsStatus> allowedFrom(QmsRecordType type, QmsStatus from) {
        var store = fetchStoreTransitions(type, from);
        if (!store.isEmpty()) {
            Set<QmsStatus> out = new LinkedHashSet<>();
            for (var t : store) {
                QmsStatus s = safeStatus(t.getToStatus());
                if (s != null) out.add(s);
            }
            return out;
        }
        return WorkflowTransition.allowedFrom(type, from);
    }

    /**
     * When the store is active: the first store transition in sort_order
     * whose action label looks like a "forward / approve / submit" is the
     * canonical forward target. Falling back to the first row that moves the
     * record on keeps the resolver useful even when action labels are free-text.
     * "Approve" never means reject, cancel, reopen or send back to draft, and a
     * closed record has nothing left to approve.
     *
     * When no store is active: the hard-coded PRIMARY_FORWARD map decides.
     */
    public Optional<QmsStatus> primaryApprovalTarget(QmsRecordType type, QmsStatus from) {
        var store = fetchStoreTransitions(type, from);
        if (!store.isEmpty()) {
            return store.stream()
                    .filter(t -> isForwardLabel(t.getActionLabel()))
                    .findFirst()
                    .or(() -> from == QmsStatus.CLOSED ? Optional.empty() : store.stream()
                            .filter(t -> !NOT_FORWARD.contains(safeStatus(t.getToStatus())))
                            .findFirst())
                    .map(t -> safeStatus(t.getToStatus()));
        }
        return WorkflowTransition.primaryApprovalTarget(type, from);
    }

    public String transitionError(QmsRecordType type, QmsStatus from, QmsStatus to) {
        return String.format(
                "Cannot transition %s record from %s to %s. Allowed next statuses: %s",
                type, from, to, allowedFrom(type, from));
    }

    public Source effectiveSource(QmsRecordType type, QmsStatus from) {
        return fetchStoreTransitions(type, from).isEmpty() ? Source.HARDCODED : Source.STORE;
    }

    // ── Store-sourced extras ──

    /** True when the live workflow has this move but an admin turned its button off. */
    public boolean isSwitchedOff(QmsRecordType type, QmsStatus from, QmsStatus to) {
        return designer.activeFor(type.name()).map(d -> designer.transitions(d.getId()).stream()
                .anyMatch(t -> Boolean.TRUE.equals(t.getIsDeleted())
                        && matchesStatus(t.getFromStatus(), from) && matchesStatus(t.getToStatus(), to)))
                .orElse(false);
    }

    /** Fields the live workflow requires on top of the built-in mandatory ones. */
    public List<WorkflowDesignerService.StageField> extraRequiredFields(QmsRecordType type, QmsStatus from) {
        return designer.liveStageFields(type, from).stream().filter(f -> f.required() && !f.locked()).toList();
    }

    public Optional<com.qms.module.admin.workflow.entity.WorkflowTransition>
            findStoreTransition(QmsRecordType type, QmsStatus from, QmsStatus to) {
        return fetchStoreTransitions(type, from).stream()
                .filter(t -> matchesStatus(t.getToStatus(), to))
                .findFirst();
    }

    /** True when the admin-authored transition has require_esign = TRUE. */
    public boolean requiresEsign(QmsRecordType type, QmsStatus from, QmsStatus to) {
        return findStoreTransition(type, from, to)
                .map(com.qms.module.admin.workflow.entity.WorkflowTransition::isRequireEsign)
                .orElse(false);
    }

    /**
     * When the store is active and the transition defines a role_gate (CSV),
     * the caller's current authorities must intersect it. SUPER_ADMIN always
     * bypasses. If no store transition / no role_gate is set, this is a no-op
     * — the positional gate in {@link WorkflowPosition} continues to apply.
     */
    public void enforceStoreRoleGate(QmsRecordType type, QmsStatus from, QmsStatus to) {
        var tx = findStoreTransition(type, from, to).orElse(null);
        if (tx == null) return;
        String csv = tx.getRoleGate();
        if (csv == null || csv.isBlank()) return;

        Set<String> gate = Arrays.stream(csv.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<String> have = currentAuthorities();
        if (have.contains("SUPER_ADMIN") || have.contains("ROLE_SUPER_ADMIN")) return;

        boolean ok = gate.stream().anyMatch(g ->
                have.contains(g) || have.contains("ROLE_" + g));
        if (!ok) {
            throw AppException.forbidden(
                    "Workflow transition from " + from + " to " + to +
                    " requires one of these roles: " + gate + ". You have: " + have + ".");
        }
    }

    // ── Helpers ──

    private List<com.qms.module.admin.workflow.entity.WorkflowTransition>
            fetchStoreTransitions(QmsRecordType type, QmsStatus from) {
        try {
            return designer.transitionsFor(type.name(), from.name());
        } catch (Exception e) {
            // A mis-configured designer row must never break the engine. Log
            // and treat it as "no store" so the hard-coded graph takes over.
            log.warn("Workflow store lookup failed for {}/{} — falling back to hard-coded: {}",
                    type, from, e.getMessage());
            return List.of();
        }
    }

    private boolean matchesStatus(String storeName, QmsStatus target) {
        return storeName != null && storeName.equalsIgnoreCase(target.name());
    }

    private QmsStatus safeStatus(String name) {
        if (name == null) return null;
        try { return QmsStatus.valueOf(name.trim().toUpperCase()); }
        catch (IllegalArgumentException e) {
            log.warn("Workflow store references unknown status \"{}\" — skipping.", name);
            return null;
        }
    }

    private boolean isForwardLabel(String label) {
        if (label == null) return false;
        String l = label.trim().toLowerCase();
        return l.equals("approve") || l.equals("submit") || l.equals("forward")
                || l.equals("send for review") || l.equals("send") || l.startsWith("forward");
    }

    private Set<String> currentAuthorities() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null) return Set.of();
        Set<String> out = new LinkedHashSet<>();
        a.getAuthorities().forEach(ga -> {
            String n = ga.getAuthority();
            out.add(n);
            if (n.startsWith("ROLE_")) out.add(n.substring(5));
        });
        return out;
    }
}
