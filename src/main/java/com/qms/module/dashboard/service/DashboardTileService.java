package com.qms.module.dashboard.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.exception.AppException;
import com.qms.module.dashboard.entity.DashboardTileVisibility;
import com.qms.module.dashboard.repository.DashboardTileVisibilityRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Loads + writes per-role dashboard tile visibility.
 *
 * Read path: a user sees a tile unless every one of their roles has it in
 * its hidden list. The union-of-visible rule means adding a role can only
 * reveal tiles, never hide them — matches how pharma QMS permissions work
 * (more roles = more access).
 *
 * Write path: admin-only; replaces the full hidden list for one role.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardTileService {

    private final DashboardTileVisibilityRepository repo;
    private final OrgSecurityService                orgSecurity;
    private final ObjectMapper                      mapper;

    private static final TypeReference<List<String>> STR_LIST = new TypeReference<>() {};

    /** Returns tile keys that should be hidden for the current user. */
    public List<String> hiddenTilesForCurrentUser() {
        if (orgSecurity.isSuperAdmin()) return List.of();
        Optional<User> u = orgSecurity.currentUser();
        if (u.isEmpty() || u.get().getRoles() == null || u.get().getRoles().isEmpty()) {
            return List.of();
        }
        Set<String> roleNames = u.get().getRoles().stream()
                .map(Role::getName).collect(Collectors.toSet());

        // A tile is hidden only if EVERY one of the user's roles hides it.
        // Start from the first role's hidden set and intersect with the rest.
        List<DashboardTileVisibility> rows = repo.findAllById(roleNames);
        if (rows.size() < roleNames.size()) {
            // At least one role has no row → nothing is unanimously hidden.
            return List.of();
        }
        Set<String> intersection = null;
        for (DashboardTileVisibility row : rows) {
            Set<String> hidden = new HashSet<>(parse(row.getHiddenTilesJson()));
            if (intersection == null) intersection = hidden;
            else intersection.retainAll(hidden);
            if (intersection.isEmpty()) break;
        }
        return intersection == null ? List.of() : new ArrayList<>(intersection);
    }

    /** Admin read — the full per-role matrix. */
    public Map<String, List<String>> allHidden() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (DashboardTileVisibility row : repo.findAll()) {
            out.put(row.getRoleName(), parse(row.getHiddenTilesJson()));
        }
        return out;
    }

    /** Admin write — replaces the hidden list for one role. */
    @Transactional
    public List<String> setHidden(String roleName, List<String> hidden) {
        if (roleName == null || roleName.isBlank()) {
            throw AppException.badRequest("roleName is required");
        }
        List<String> clean = hidden == null ? List.of()
                : hidden.stream().filter(s -> s != null && !s.isBlank()).distinct().toList();
        DashboardTileVisibility row = repo.findById(roleName)
                .orElseGet(() -> DashboardTileVisibility.builder().roleName(roleName).build());
        row.setHiddenTilesJson(serialize(clean));
        row.setUpdatedBy(orgSecurity.currentUser().map(User::getUsername).orElse("system"));
        repo.save(row);
        log.info("Dashboard tile visibility updated for role {}: hidden={}", roleName, clean);
        return clean;
    }

    // ── helpers ───────────────────────────────────────────────

    private List<String> parse(String json) {
        if (json == null || json.isBlank()) return List.of();
        try { return mapper.readValue(json, STR_LIST); }
        catch (Exception e) {
            log.warn("Could not parse dashboard_tile_visibility.hidden_tiles ({}): {}", json, e.getMessage());
            return List.of();
        }
    }

    private String serialize(List<String> list) {
        try { return mapper.writeValueAsString(list); }
        catch (Exception e) { return "[]"; }
    }
}
