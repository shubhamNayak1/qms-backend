package com.qms.module.audit.service;

import com.qms.common.enums.AuditModule;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** What was signed with a password, as 21 CFR 11.50 asks for it on a printout: who, when and with what meaning. */
@Component
@RequiredArgsConstructor
public class SignedActions {

    private final NamedParameterJdbcTemplate jdbc;

    /** Rows for a printed table, oldest first. */
    public List<Map<String, Object>> of(AuditModule module, String entityType, Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.queryForList("""
                SELECT COALESCE(NULLIF(user_full_name, ''), username) || ' (' || username || ')' AS "Signed by", signature_meaning AS "Meaning", description AS "What was done",
                       event_timestamp AS "Date and time"
                  FROM audit_logs WHERE module = :module AND entity_type = :type AND entity_id IN (:ids) AND outcome = 'SUCCESS' AND signature_meaning IS NOT NULL
                 ORDER BY id""", Map.of("module", module.name(), "type", entityType, "ids", ids));
    }
}
