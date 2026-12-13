package com.qms.module.admin.fieldvisibility.service;

import com.qms.common.exception.AppException;
import com.qms.module.admin.fieldvisibility.entity.FieldVisibility;
import com.qms.module.admin.fieldvisibility.repository.FieldVisibilityRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Phase 4 Stage 1C — Field visibility per role.
 *
 * Precedence:
 *  - UNION across the user's current roles: if ANY of the user's
 *    roles permits visible/editable for the (recordType,fieldKey),
 *    the field is visible/editable. This matches how role
 *    permissions combine elsewhere in the app.
 *  - If no row exists at all for a (recordType,fieldKey,role),
 *    the default is visible = true, editable = true. We hide/lock
 *    by opt-in, which keeps new fields usable until the admin
 *    gets round to configuring them.
 *
 * Returned DTO shape (sent to the UI):
 *   {
 *     fieldKey: { visible: true/false, editable: true/false }
 *   }
 * UI gates both "render this field" and "allow this field in the
 * update POST". The service's enforce(...) method is the server-
 * side counterpart modules call before accepting any update.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FieldVisibilityService {

    public record FieldRule(boolean visible, boolean editable) {
        static FieldRule allOn() { return new FieldRule(true, true); }
    }

    private final FieldVisibilityRepository repo;

    // ── Admin CRUD ──

    @Transactional(readOnly = true)
    public List<FieldVisibility> listAll(String recordType) {
        return repo.findAllByRecordTypeAndIsDeletedFalse(recordType);
    }

    @Transactional
    public FieldVisibility save(FieldVisibility req) {
        if (req.getRecordType() == null || req.getFieldKey() == null || req.getRoleName() == null) {
            throw AppException.badRequest("recordType, fieldKey, roleName are required.");
        }
        FieldVisibility row = req.getId() == null
                ? repo.findByRecordTypeAndFieldKeyAndRoleNameAndIsDeletedFalse(
                        req.getRecordType(), req.getFieldKey(), req.getRoleName())
                      .orElseGet(FieldVisibility::new)
                : repo.findByIdAndIsDeletedFalse(req.getId())
                      .orElseThrow(() -> AppException.notFound("FieldVisibility", req.getId()));

        row.setRecordType(req.getRecordType());
        row.setFieldKey(req.getFieldKey());
        row.setRoleName(req.getRoleName());
        row.setVisible(req.isVisible());
        row.setEditable(req.isEditable());
        return repo.save(row);
    }

    @Transactional
    public void delete(Long id) {
        FieldVisibility r = repo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("FieldVisibility", id));
        r.setIsDeleted(true);
        repo.save(r);
    }

    // ── Runtime resolution ──

    @Transactional(readOnly = true)
    public Map<String, FieldRule> rulesForCurrentUser(String recordType) {
        return rulesFor(recordType, currentRoleNames());
    }

    @Transactional(readOnly = true)
    public Map<String, FieldRule> rulesFor(String recordType, Set<String> roleNames) {
        if (roleNames == null || roleNames.isEmpty()) return Map.of();
        Map<String, FieldRule> merged = new HashMap<>();
        for (FieldVisibility v : repo.findAllByRecordTypeAndRoleNameInAndIsDeletedFalse(recordType, roleNames)) {
            FieldRule prev = merged.get(v.getFieldKey());
            if (prev == null) {
                merged.put(v.getFieldKey(), new FieldRule(v.isVisible(), v.isEditable()));
            } else {
                merged.put(v.getFieldKey(),
                        new FieldRule(prev.visible() || v.isVisible(),
                                      prev.editable() || v.isEditable()));
            }
        }
        return merged;
    }

    /**
     * Server-side guard called from module update endpoints. Throws if the
     * caller's roles are not permitted to edit <code>fieldKey</code> on
     * <code>recordType</code>. Fields with no configured rule default to
     * editable for everyone.
     */
    @Transactional(readOnly = true)
    public void enforceEditable(String recordType, String fieldKey) {
        FieldRule r = rulesForCurrentUser(recordType).getOrDefault(fieldKey, FieldRule.allOn());
        if (!r.editable()) {
            throw AppException.forbidden("Field \"" + fieldKey + "\" is not editable for your role on this record.");
        }
    }

    /** Filter an incoming update map down to the fields the user may edit. */
    @Transactional(readOnly = true)
    public <V> Map<String, V> filterWritable(String recordType, Map<String, V> incoming) {
        if (incoming == null || incoming.isEmpty()) return Map.of();
        Map<String, FieldRule> rules = rulesForCurrentUser(recordType);
        Map<String, V> out = new LinkedHashMap<>();
        for (Map.Entry<String, V> e : incoming.entrySet()) {
            FieldRule r = rules.getOrDefault(e.getKey(), FieldRule.allOn());
            if (r.editable()) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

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
}
