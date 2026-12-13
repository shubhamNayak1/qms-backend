package com.qms.module.admin.featureflag.service;

import com.qms.common.exception.AppException;
import com.qms.module.admin.featureflag.entity.FeatureFlag;
import com.qms.module.admin.featureflag.entity.FeatureFlagChange;
import com.qms.module.admin.featureflag.repository.FeatureFlagChangeRepository;
import com.qms.module.admin.featureflag.repository.FeatureFlagRepository;
import com.qms.module.user.entity.User;
import com.qms.module.org.service.OrgSecurityService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phase 4 Stage 1B — Feature-flag framework.
 *
 * A flag is OFF unless {@code enabled = true}. When on, the
 * rollout strategy narrows the set:
 *
 *   GLOBAL      everyone evaluates true.
 *   TARGETED    only users whose id is in target_user_ids_json
 *               OR whose role matches target_role_names_json
 *               OR whose site matches target_site_ids_json
 *               evaluate true. Any match wins.
 *   PERCENTAGE  rolls out to rollout_percent % of users,
 *               deterministically keyed by hash(flagKey + userId),
 *               so the same user always gets the same answer.
 *
 * environment_scope ("ALL" | "DEV" | "STAGING" | "PROD") gates
 * the flag against ${app.env}; a mismatch forces false.
 *
 * Every write produces a qms_feature_flag_change row (append-only)
 * for the 21 CFR Part 11 audit trail.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FeatureFlagService {

    private final FeatureFlagRepository       flagRepo;
    private final FeatureFlagChangeRepository changeRepo;
    private final OrgSecurityService          security;

    @Value("${app.env:PROD}")
    private String currentEnv;

    // ── CRUD ──

    @Transactional(readOnly = true)
    public List<FeatureFlag> listAll() {
        return flagRepo.findAllByIsDeletedFalseOrderByFlagKeyAsc();
    }

    @Transactional
    public FeatureFlag save(FeatureFlag req, String reason) {
        if (req.getFlagKey() == null || req.getLabel() == null) {
            throw AppException.badRequest("flagKey and label are required.");
        }
        FeatureFlag row = req.getId() == null
                ? flagRepo.findByFlagKeyAndIsDeletedFalse(req.getFlagKey()).orElseGet(FeatureFlag::new)
                : flagRepo.findByIdAndIsDeletedFalse(req.getId())
                          .orElseThrow(() -> AppException.notFound("FeatureFlag", req.getId()));

        boolean creating = row.getId() == null;
        String before = creating ? null : snapshot(row);

        if (creating) {
            row.setFlagKey(req.getFlagKey());
        } else if (!row.getFlagKey().equals(req.getFlagKey())) {
            throw AppException.badRequest("flagKey is immutable (delete + recreate).");
        }
        row.setLabel(req.getLabel());
        row.setDescription(req.getDescription());
        row.setEnabled(req.isEnabled());
        row.setRolloutStrategy(req.getRolloutStrategy() == null
                ? FeatureFlag.RolloutStrategy.GLOBAL : req.getRolloutStrategy());

        Integer pct = req.getRolloutPercent();
        if (row.getRolloutStrategy() == FeatureFlag.RolloutStrategy.PERCENTAGE) {
            if (pct == null || pct < 0 || pct > 100) {
                throw AppException.badRequest("rolloutPercent must be 0..100 for PERCENTAGE strategy.");
            }
        }
        row.setRolloutPercent(pct);
        row.setTargetUserIdsJson(req.getTargetUserIdsJson());
        row.setTargetRoleNamesJson(req.getTargetRoleNamesJson());
        row.setTargetSiteIdsJson(req.getTargetSiteIdsJson());
        row.setEnvironmentScope(req.getEnvironmentScope() == null ? "ALL" : req.getEnvironmentScope());

        FeatureFlag saved = flagRepo.save(row);
        recordChange(saved.getId(), before, snapshot(saved), reason);
        return saved;
    }

    @Transactional
    public void delete(Long id, String reason) {
        FeatureFlag f = flagRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("FeatureFlag", id));
        String before = snapshot(f);
        f.setIsDeleted(true);
        flagRepo.save(f);
        recordChange(id, before, "{\"deleted\":true}", reason == null ? "flag deleted" : reason);
    }

    @Transactional(readOnly = true)
    public List<FeatureFlagChange> auditTrail(Long flagId) {
        return changeRepo.findAllByFlagIdAndIsDeletedFalseOrderByChangedAtDesc(flagId);
    }

    // ── Evaluation ──

    /** Resolves for the currently authenticated user, if any. */
    @Transactional(readOnly = true)
    public boolean isOn(String flagKey) {
        Optional<FeatureFlag> f = flagRepo.findByFlagKeyAndIsDeletedFalse(flagKey);
        if (f.isEmpty()) return false;
        Optional<User> u = security.currentUser();
        return isOn(f.get(),
                    u.map(User::getId).orElse(null),
                    currentRoleNames(),
                    u.map(User::getPrimarySiteId).orElse(null));
    }

    /** Programmatic evaluation — used by schedulers and other non-request contexts. */
    @Transactional(readOnly = true)
    public boolean isOn(String flagKey, Long userId, Set<String> roleNames, Long siteId) {
        return flagRepo.findByFlagKeyAndIsDeletedFalse(flagKey)
                .map(f -> isOn(f, userId, roleNames, siteId))
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public Map<String, Boolean> bootstrap() {
        Optional<User> u = security.currentUser();
        Long userId = u.map(User::getId).orElse(null);
        Long siteId = u.map(User::getPrimarySiteId).orElse(null);
        Set<String> roles = currentRoleNames();
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (FeatureFlag f : flagRepo.findAllByIsDeletedFalseOrderByFlagKeyAsc()) {
            out.put(f.getFlagKey(), isOn(f, userId, roles, siteId));
        }
        return out;
    }

    private boolean isOn(FeatureFlag f, Long userId, Set<String> roleNames, Long siteId) {
        if (!f.isEnabled()) return false;
        String scope = f.getEnvironmentScope() == null ? "ALL" : f.getEnvironmentScope();
        if (!"ALL".equalsIgnoreCase(scope) && !scope.equalsIgnoreCase(currentEnv)) return false;

        return switch (f.getRolloutStrategy()) {
            case GLOBAL     -> true;
            case PERCENTAGE -> {
                if (userId == null || f.getRolloutPercent() == null) yield false;
                int bucket = Math.floorMod(Objects.hash(f.getFlagKey(), userId), 100);
                yield bucket < f.getRolloutPercent();
            }
            case TARGETED -> matchesTargeting(f, userId, roleNames, siteId);
        };
    }

    private boolean matchesTargeting(FeatureFlag f, Long userId, Set<String> roleNames, Long siteId) {
        if (userId != null && jsonArrayContainsLong(f.getTargetUserIdsJson(), userId)) return true;
        if (siteId != null && jsonArrayContainsLong(f.getTargetSiteIdsJson(), siteId)) return true;
        if (roleNames != null) {
            for (String r : roleNames) {
                if (jsonArrayContainsString(f.getTargetRoleNamesJson(), r)) return true;
            }
        }
        return false;
    }

    // ── Helpers ──

    private Set<String> currentRoleNames() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null) return Set.of();
        Set<String> out = new HashSet<>();
        a.getAuthorities().forEach(ga -> {
            String n = ga.getAuthority();
            out.add(n.startsWith("ROLE_") ? n.substring(5) : n);
        });
        return out;
    }

    private void recordChange(Long flagId, String before, String after, String reason) {
        User me = security.currentUser().orElse(null);
        FeatureFlagChange c = FeatureFlagChange.builder()
                .flagId(flagId)
                .changedAt(LocalDateTime.now())
                .changedById(me == null ? null : me.getId())
                .changedByName(me == null ? null : me.getFullName())
                .beforeJson(before)
                .afterJson(after)
                .reason(reason)
                .build();
        changeRepo.save(c);
    }

    private String snapshot(FeatureFlag f) {
        // Tiny hand-rolled JSON — keeps the snapshot stable/sortable and avoids
        // dragging an ObjectMapper reference into this service.
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"enabled\":").append(f.isEnabled()).append(',');
        sb.append("\"strategy\":\"").append(f.getRolloutStrategy()).append("\",");
        sb.append("\"percent\":").append(f.getRolloutPercent()).append(',');
        sb.append("\"env\":\"").append(f.getEnvironmentScope() == null ? "ALL" : f.getEnvironmentScope()).append("\",");
        sb.append("\"users\":").append(nullable(f.getTargetUserIdsJson())).append(',');
        sb.append("\"roles\":").append(nullable(f.getTargetRoleNamesJson())).append(',');
        sb.append("\"sites\":").append(nullable(f.getTargetSiteIdsJson()));
        sb.append('}');
        return sb.toString();
    }

    private String nullable(String json) {
        return (json == null || json.isBlank()) ? "null" : json;
    }

    // ── JSON-array matchers (no JSON dep) ──

    private boolean jsonArrayContainsLong(String json, long needle) {
        if (json == null || json.isBlank()) return false;
        Matcher m = Pattern.compile("-?\\d+").matcher(json);
        while (m.find()) {
            try { if (Long.parseLong(m.group()) == needle) return true; }
            catch (NumberFormatException ignored) {}
        }
        return false;
    }

    private boolean jsonArrayContainsString(String json, String needle) {
        if (json == null || json.isBlank() || needle == null) return false;
        Matcher m = Pattern.compile("\"([^\"]+)\"").matcher(json);
        while (m.find()) {
            if (m.group(1).equalsIgnoreCase(needle)) return true;
        }
        return false;
    }
}
