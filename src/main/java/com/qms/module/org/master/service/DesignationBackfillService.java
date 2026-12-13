package com.qms.module.org.master.service;

import com.qms.module.org.master.entity.Designation;
import com.qms.module.org.master.repository.DesignationRepository;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Phase 4 Stage 7K — Designation-string → designation_id backfill.
 *
 * V93 runs the matching UPDATE once at migration time; the service
 * exposes a re-runnable admin tool that:
 *   • lists which users still carry a designation string but no
 *     designation_id (unmatched);
 *   • for the match-able subset, flips designation_id based on
 *     case-insensitive trim match against qms_designation.title.
 *
 * Also offers a lookup helper {@link #resolveId(String)} that the
 * user create / update path can call so new rows never end up in the
 * split state again.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DesignationBackfillService {

    private final UserRepository          userRepository;
    private final DesignationRepository   designationRepository;

    /**
     * Resolve a free-text designation to a {@link Designation#getId() id}
     * via case-insensitive trim match. Returns {@link Optional#empty()}
     * when nothing matches; the caller decides whether to log, raise, or
     * fall back to the legacy string column.
     */
    @Transactional(readOnly = true)
    public Optional<Long> resolveId(String designationText) {
        if (designationText == null || designationText.isBlank()) return Optional.empty();
        String needle = designationText.trim().toLowerCase();
        return designationRepository.findAllByIsDeletedFalseOrderByTitleAsc()
                .stream()
                .filter(d -> d.getTitle() != null
                          && needle.equals(d.getTitle().trim().toLowerCase()))
                .findFirst()
                .map(Designation::getId);
    }

    /**
     * Re-run the backfill across all users. Idempotent — only touches
     * rows where designation_id is null AND the string matches a known
     * Designation. Returns a report the admin can inspect.
     */
    @Transactional
    public Map<String, Object> runBackfill() {
        // Pre-build a case-insensitive title → id index so the sweep is O(N+M)
        // rather than O(N*M).
        Map<String, Long> titleIndex = new HashMap<>();
        for (Designation d : designationRepository.findAllByIsDeletedFalseOrderByTitleAsc()) {
            if (d.getTitle() == null) continue;
            titleIndex.put(d.getTitle().trim().toLowerCase(), d.getId());
        }

        int matched = 0;
        int alreadyLinked = 0;
        int blankString = 0;
        List<Map<String, Object>> unmatched = new java.util.ArrayList<>();

        for (User u : userRepository.findAll()) {
            if (u.getDesignationId() != null) {
                alreadyLinked++;
                continue;
            }
            String s = u.getDesignation();
            if (s == null || s.isBlank()) {
                blankString++;
                continue;
            }
            Long id = titleIndex.get(s.trim().toLowerCase());
            if (id != null) {
                u.setDesignationId(id);
                userRepository.save(u);
                matched++;
            } else {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("userId",       u.getId());
                row.put("username",     u.getUsername());
                row.put("designation",  s);
                unmatched.add(row);
            }
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("matched",       matched);
        report.put("alreadyLinked", alreadyLinked);
        report.put("blankString",   blankString);
        report.put("unmatchedCount", unmatched.size());
        report.put("unmatched",     unmatched);
        log.info("Designation backfill: matched={}, alreadyLinked={}, blank={}, unmatched={}",
                matched, alreadyLinked, blankString, unmatched.size());
        return report;
    }
}
