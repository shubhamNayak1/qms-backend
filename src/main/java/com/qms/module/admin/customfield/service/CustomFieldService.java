package com.qms.module.admin.customfield.service;

import com.qms.common.exception.AppException;
import com.qms.module.admin.customfield.entity.CustomFieldDefinition;
import com.qms.module.admin.customfield.entity.CustomFieldValue;
import com.qms.module.admin.customfield.repository.CustomFieldDefinitionRepository;
import com.qms.module.admin.customfield.repository.CustomFieldValueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Phase 4 Stage 1A — Admin-defined custom fields per record type.
 *
 * - Definitions are keyed by (record_type, field_key) and own the
 *   schema: data_type, required/enabled, picklist options, regex
 *   pattern, min/max for numeric.
 * - Values are polymorphic — one <code>qms_custom_field_value</code>
 *   table serves every module, keyed by (record_type, record_id,
 *   field_key). Adding a new record type to the system never requires
 *   a schema change for custom fields.
 *
 * {@link #save(String, Long, Map)} is the single write path used by
 * every module's create/update code. It coerces each incoming value
 * against its definition's data_type and enforces required + regex +
 * min/max + picklist membership.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CustomFieldService {

    private final CustomFieldDefinitionRepository defRepo;
    private final CustomFieldValueRepository      valRepo;

    // ── Definitions ──

    @Transactional(readOnly = true)
    public List<CustomFieldDefinition> listAll() {
        return defRepo.findAllByIsDeletedFalseOrderByRecordTypeAscSortOrderAsc();
    }

    @Transactional(readOnly = true)
    public List<CustomFieldDefinition> listFor(String recordType) {
        return defRepo.findAllByRecordTypeAndIsDeletedFalseOrderBySortOrderAsc(recordType);
    }

    @Transactional(readOnly = true)
    public List<CustomFieldDefinition> activeFor(String recordType) {
        return defRepo.findAllByRecordTypeAndEnabledTrueAndIsDeletedFalseOrderBySortOrderAsc(recordType);
    }

    @Transactional
    public CustomFieldDefinition saveDefinition(CustomFieldDefinition req) {
        if (req.getRecordType() == null || req.getFieldKey() == null || req.getLabel() == null) {
            throw AppException.badRequest("recordType, fieldKey, label are required.");
        }
        CustomFieldDefinition row = req.getId() == null
                ? defRepo.findByRecordTypeAndFieldKeyAndIsDeletedFalse(req.getRecordType(), req.getFieldKey())
                         .orElseGet(CustomFieldDefinition::new)
                : defRepo.findByIdAndIsDeletedFalse(req.getId())
                         .orElseThrow(() -> AppException.notFound("CustomFieldDefinition", req.getId()));

        boolean creating = row.getId() == null;
        if (creating) {
            row.setRecordType(req.getRecordType());
            row.setFieldKey(req.getFieldKey());
        } else {
            // Immutable after create: fieldKey, dataType (otherwise existing values could break)
            if (!row.getFieldKey().equals(req.getFieldKey())
                    || !row.getRecordType().equals(req.getRecordType())) {
                throw AppException.badRequest("fieldKey and recordType are immutable after creation.");
            }
            if (req.getDataType() != null && req.getDataType() != row.getDataType()) {
                throw AppException.badRequest("data_type is immutable after creation (delete + recreate the field).");
            }
        }
        row.setLabel(req.getLabel());
        if (creating) row.setDataType(req.getDataType() == null ? CustomFieldDefinition.DataType.STRING : req.getDataType());
        row.setRequired(req.isRequired());
        row.setEnabled(req.isEnabled());
        row.setSortOrder(req.getSortOrder() == null ? 0 : req.getSortOrder());
        row.setHelpText(req.getHelpText());
        row.setOptionsJson(req.getOptionsJson());
        row.setRegexPattern(req.getRegexPattern());
        row.setMinValue(req.getMinValue());
        row.setMaxValue(req.getMaxValue());
        return defRepo.save(row);
    }

    @Transactional
    public void deleteDefinition(Long id) {
        CustomFieldDefinition d = defRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("CustomFieldDefinition", id));
        d.setIsDeleted(true);
        defRepo.save(d);
    }

    // ── Values ──

    @Transactional(readOnly = true)
    public Map<String, String> load(String recordType, Long recordId) {
        Map<String, String> out = new LinkedHashMap<>();
        for (CustomFieldValue v : valRepo.findAllByRecordTypeAndRecordIdAndIsDeletedFalse(recordType, recordId)) {
            out.put(v.getFieldKey(), v.getValueText());
        }
        return out;
    }

    @Transactional
    public Map<String, String> save(String recordType, Long recordId, Map<String, String> incoming) {
        if (recordType == null || recordId == null) {
            throw AppException.badRequest("recordType and recordId are required.");
        }
        Map<String, String> payload = incoming == null ? Map.of() : incoming;
        List<CustomFieldDefinition> defs = defRepo
                .findAllByRecordTypeAndEnabledTrueAndIsDeletedFalseOrderBySortOrderAsc(recordType);

        // Validate required across every enabled definition, not just the keys the caller sent
        for (CustomFieldDefinition def : defs) {
            String raw = payload.get(def.getFieldKey());
            if (def.isRequired() && (raw == null || raw.isBlank())) {
                throw AppException.badRequest("Required custom field missing: " + def.getLabel());
            }
            if (raw != null && !raw.isBlank()) validateAgainst(def, raw);
        }

        // Write every key the caller supplied that has a matching enabled definition
        Map<String, CustomFieldDefinition> defByKey = new HashMap<>();
        defs.forEach(d -> defByKey.put(d.getFieldKey(), d));

        for (Map.Entry<String, String> e : payload.entrySet()) {
            CustomFieldDefinition def = defByKey.get(e.getKey());
            if (def == null) continue;                      // silently drop unknown keys
            CustomFieldValue row = valRepo
                    .findByRecordTypeAndRecordIdAndFieldKeyAndIsDeletedFalse(recordType, recordId, e.getKey())
                    .orElseGet(CustomFieldValue::new);
            row.setRecordType(recordType);
            row.setRecordId(recordId);
            row.setFieldKey(e.getKey());
            row.setValueText(e.getValue());
            valRepo.save(row);
        }
        return load(recordType, recordId);
    }

    private void validateAgainst(CustomFieldDefinition def, String raw) {
        switch (def.getDataType()) {
            case STRING, TEXT -> {
                if (def.getRegexPattern() != null && !def.getRegexPattern().isBlank()
                        && !Pattern.compile(def.getRegexPattern()).matcher(raw).matches()) {
                    throw AppException.badRequest(def.getLabel() + " does not match the configured pattern.");
                }
            }
            case NUMBER -> {
                BigDecimal n;
                try { n = new BigDecimal(raw.trim()); }
                catch (NumberFormatException ex) { throw AppException.badRequest(def.getLabel() + " must be a number."); }
                if (def.getMinValue() != null && n.compareTo(def.getMinValue()) < 0) {
                    throw AppException.badRequest(def.getLabel() + " below minimum (" + def.getMinValue() + ").");
                }
                if (def.getMaxValue() != null && n.compareTo(def.getMaxValue()) > 0) {
                    throw AppException.badRequest(def.getLabel() + " above maximum (" + def.getMaxValue() + ").");
                }
            }
            case BOOLEAN -> {
                String s = raw.trim().toLowerCase();
                if (!s.equals("true") && !s.equals("false")) {
                    throw AppException.badRequest(def.getLabel() + " must be true or false.");
                }
            }
            case DATE -> {
                try { LocalDate.parse(raw.trim()); }
                catch (Exception ex) { throw AppException.badRequest(def.getLabel() + " must be an ISO-8601 date (yyyy-MM-dd)."); }
            }
            case DATETIME -> {
                try { LocalDateTime.parse(raw.trim()); }
                catch (Exception ex) { throw AppException.badRequest(def.getLabel() + " must be an ISO-8601 datetime."); }
            }
            case PICKLIST, MULTIPICKLIST -> {
                if (def.getOptionsJson() == null) break;
                Set<String> allowed = pickListValues(def.getOptionsJson());
                if (allowed.isEmpty()) break;
                String[] parts = def.getDataType() == CustomFieldDefinition.DataType.MULTIPICKLIST
                        ? raw.split(",")
                        : new String[] { raw };
                for (String p : parts) {
                    if (!allowed.contains(p.trim())) {
                        throw AppException.badRequest(def.getLabel() + " value \"" + p.trim() + "\" not in the picklist.");
                    }
                }
            }
        }
    }

    /**
     * Pulls the value tokens out of options_json without a JSON dep. Accepts
     * either a bare array of strings ({@code ["A","B"]}) or array of
     * {@code {"value":"A","label":"Alpha"}} objects.
     */
    private Set<String> pickListValues(String json) {
        Set<String> out = new HashSet<>();
        // Match either "value":"..." or standalone "..." tokens. Good enough
        // for the admin-authored picklists we accept here.
        java.util.regex.Matcher kv = Pattern.compile("\"value\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        while (kv.find()) out.add(kv.group(1));
        if (!out.isEmpty()) return out;
        java.util.regex.Matcher bare = Pattern.compile("\"([^\"]+)\"").matcher(json);
        while (bare.find()) out.add(bare.group(1));
        return out;
    }
}
