package com.qms.module.qms.changecontrol.taxonomy.service;

import com.qms.common.exception.AppException;
import com.qms.module.qms.changecontrol.taxonomy.entity.CcQualitySystem;
import com.qms.module.qms.changecontrol.taxonomy.entity.CcSubtype;
import com.qms.module.qms.changecontrol.taxonomy.repository.CcQualitySystemRepository;
import com.qms.module.qms.changecontrol.taxonomy.repository.CcSubtypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Phase 4 Stage 7A — Change Control taxonomy service.
 *
 * Pure read service for the Quality System × Subtype pick-list the
 * CC initiation form renders. Both tables are small, rarely changed,
 * and loaded entirely per call; no pagination.
 *
 * Label resolution ({@link #labelFor}) is used by
 * ChangeControlService.toResponse to decorate the two codes with
 * human-readable display names in one trip.
 */
@Service
@RequiredArgsConstructor
public class CcTaxonomyService {

    private final CcQualitySystemRepository qsRepo;
    private final CcSubtypeRepository       stRepo;

    @Transactional(readOnly = true)
    public List<CcQualitySystem> qualitySystems() {
        return qsRepo.findAllByActiveTrueOrderBySortOrderAscDisplayNameAsc();
    }

    @Transactional(readOnly = true)
    public List<CcSubtype> subtypes() {
        return stRepo.findAllByActiveTrueOrderBySortOrderAscDisplayNameAsc();
    }

    @Transactional(readOnly = true)
    public List<CcSubtype> subtypesFor(String qualitySystemCode) {
        if (qualitySystemCode == null || qualitySystemCode.isBlank()) {
            throw AppException.badRequest("qualitySystemCode is required.");
        }
        return stRepo.findAllByQualitySystemCodeAndActiveTrueOrderBySortOrderAscDisplayNameAsc(
                qualitySystemCode);
    }

    /**
     * Fast label lookup used by ChangeControlService.toResponse — no
     * N+1 concern because both tables are tiny (6 + 17 rows).
     */
    @Transactional(readOnly = true)
    public Map<String, String> qsLabelMap() {
        Map<String, String> out = new HashMap<>();
        qsRepo.findAll().forEach(q -> out.put(q.getCode(), q.getDisplayName()));
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, String> subtypeLabelMap() {
        Map<String, String> out = new HashMap<>();
        stRepo.findAll().forEach(s -> out.put(s.getCode(), s.getDisplayName()));
        return out;
    }

    /**
     * Validates that the pair the user chose exists AND the subtype
     * belongs to the chosen quality system. Called from Change
     * Control create / update.
     */
    @Transactional(readOnly = true)
    public void validatePair(String qualitySystemCode, String ccSubtypeCode) {
        if (qualitySystemCode == null && ccSubtypeCode == null) return;
        if (qualitySystemCode == null || qualitySystemCode.isBlank()) {
            throw AppException.badRequest("qualitySystemCode is required when a subtype is set.");
        }
        if (!qsRepo.existsById(qualitySystemCode)) {
            throw AppException.badRequest("Unknown qualitySystemCode: " + qualitySystemCode);
        }
        if (ccSubtypeCode == null || ccSubtypeCode.isBlank()) return;
        CcSubtype st = stRepo.findById(ccSubtypeCode)
                .orElseThrow(() -> AppException.badRequest("Unknown ccSubtypeCode: " + ccSubtypeCode));
        if (!st.getQualitySystemCode().equals(qualitySystemCode)) {
            throw AppException.badRequest(
                    "Subtype " + ccSubtypeCode + " does not belong to quality system " + qualitySystemCode);
        }
    }
}
