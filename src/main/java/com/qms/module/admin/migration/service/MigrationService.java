package com.qms.module.admin.migration.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.admin.migration.entity.MigrationJob;
import com.qms.module.admin.migration.entity.MigrationRow;
import com.qms.module.admin.migration.repository.MigrationJobRepository;
import com.qms.module.admin.migration.repository.MigrationRowRepository;
import com.qms.module.org.service.OrgSecurityService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Phase 3 Block #10 — data-migration admin service.
 *
 * Supports a two-step workflow:
 *   1. uploadCsv()    parses the CSV, saves raw per-row JSON on
 *                     MigrationRow, moves job to VALIDATED.
 *   2. runImport()    hands each row to the module-specific importer
 *                     (REQUIRES_NEW tx per row so one bad row does not
 *                     abort the whole batch). Successful rows record
 *                     target_record_id + number; failed rows record
 *                     the error message. The job ends in COMPLETED /
 *                     PARTIAL / FAILED depending on counts.
 *
 * Module-specific create logic lives in `TargetImporter` implementations
 * registered under their TargetKind — this class does the orchestration
 * only, so adding a new target kind is additive.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MigrationService {

    private static final DateTimeFormatter JN_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final com.qms.module.qms.common.service.RecordNumberGenerator numbers;
    private final MigrationJobRepository jobRepo;
    private final MigrationRowRepository rowRepo;
    private final OrgSecurityService     orgSecurity;
    private final ObjectMapper           json = new ObjectMapper();
    private final List<TargetImporter>   importers;

    // ── Job list / get / create ──

    @Transactional(readOnly = true)
    public List<MigrationJob> list() {
        return jobRepo.findAllByIsDeletedFalseOrderByIdDesc();
    }

    @Transactional(readOnly = true)
    public MigrationJob get(Long id) {
        return jobRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("MigrationJob", id));
    }

    @Transactional(readOnly = true)
    public List<MigrationRow> rows(Long jobId) {
        return rowRepo.findAllByJobIdAndIsDeletedFalseOrderByRowIndexAsc(jobId);
    }

    @Transactional
    public MigrationJob create(MigrationJob req) {
        if (req.getTargetKind() == null) throw AppException.badRequest("targetKind is required.");
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        MigrationJob row = MigrationJob.builder()
                .jobNumber(nextJobNumber(LocalDate.now(ZoneIds.app())))
                .targetKind(req.getTargetKind())
                .sourceLabel(req.getSourceLabel())
                .mappingJson(req.getMappingJson())
                .status(MigrationJob.Status.DRAFT)
                .uploadedById(me.getId())
                .uploadedByName(me.getFullName())
                .build();
        return jobRepo.save(row);
    }

    // ── CSV upload ──

    @Transactional
    public MigrationJob uploadCsv(Long jobId, InputStream csv) {
        MigrationJob job = get(jobId);
        if (job.getStatus() != MigrationJob.Status.DRAFT && job.getStatus() != MigrationJob.Status.VALIDATED) {
            throw AppException.badRequest("CSV can only be uploaded in DRAFT/VALIDATED state (now " + job.getStatus() + ").");
        }

        int idx = 0;
        List<String> headers = null;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(csv, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] cells = splitCsv(line);
                if (headers == null) {
                    headers = Arrays.asList(cells);
                    continue;
                }
                Map<String, String> payload = new LinkedHashMap<>();
                for (int i = 0; i < headers.size() && i < cells.length; i++) {
                    payload.put(headers.get(i).trim(), cells[i]);
                }
                MigrationRow row = MigrationRow.builder()
                        .jobId(jobId)
                        .rowIndex(idx++)
                        .sourceJson(json.writeValueAsString(payload))
                        .outcome(MigrationRow.Outcome.PENDING)
                        .build();
                rowRepo.save(row);
            }
        } catch (IOException e) {
            throw AppException.badRequest("Failed to parse CSV: " + e.getMessage());
        }

        job.setTotalRows(idx);
        job.setSuccessRows(0);
        job.setFailedRows(0);
        job.setStatus(MigrationJob.Status.VALIDATED);
        job.setUploadedAt(ZoneIds.nowApp());
        return jobRepo.save(job);
    }

    // ── Run import ──

    @Transactional
    public MigrationJob runImport(Long jobId) {
        MigrationJob job = get(jobId);
        if (job.getStatus() != MigrationJob.Status.VALIDATED) {
            throw AppException.badRequest("Only VALIDATED jobs can run (now " + job.getStatus() + ").");
        }
        job.setStatus(MigrationJob.Status.RUNNING);
        jobRepo.save(job);

        TargetImporter importer = importers.stream()
                .filter(i -> i.handles(job.getTargetKind()))
                .findFirst()
                .orElse(null);

        int ok = 0, fail = 0;
        for (MigrationRow row : rowRepo.findAllByJobIdAndIsDeletedFalseOrderByRowIndexAsc(jobId)) {
            if (row.getOutcome() == MigrationRow.Outcome.SUCCESS) { ok++; continue; }
            try {
                if (importer == null) {
                    throw new IllegalStateException("No importer registered for " + job.getTargetKind());
                }
                importRow(row, job, importer);
                ok++;
            } catch (Exception e) {
                row.setOutcome(MigrationRow.Outcome.FAILED);
                row.setErrorMessage(e.getMessage());
                rowRepo.save(row);
                fail++;
            }
        }

        job.setSuccessRows(ok);
        job.setFailedRows(fail);
        job.setCompletedAt(ZoneIds.nowApp());
        if (fail == 0) {
            job.setStatus(MigrationJob.Status.COMPLETED);
        } else if (ok == 0) {
            job.setStatus(MigrationJob.Status.FAILED);
            job.setLastError("All rows failed.");
        } else {
            job.setStatus(MigrationJob.Status.PARTIAL);
        }
        return jobRepo.save(job);
    }

    @SuppressWarnings("unchecked")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    protected void importRow(MigrationRow row, MigrationJob job, TargetImporter importer) throws Exception {
        Map<String, String> payload = json.readValue(row.getSourceJson(), Map.class);
        TargetImporter.ImportResult res = importer.importOne(job, payload);
        row.setOutcome(MigrationRow.Outcome.SUCCESS);
        row.setTargetRecordId(res.targetId());
        row.setTargetRecordNumber(res.targetNumber());
        row.setErrorMessage(null);
        rowRepo.save(row);
    }

    private String nextJobNumber(LocalDate today) {
        String prefix = "MIG-" + JN_FMT.format(today) + "-";
        numbers.oneAtATime("migration");
        long seq = jobRepo.countByJobNumberStartingWith(prefix) + 1;
        return String.format("%s%04d", prefix, seq);
    }

    // simple RFC-4180 lite: handles quoted commas but not escaped quotes
    private static String[] splitCsv(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQ = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') inQ = !inQ;
            else if (c == ',' && !inQ) { out.add(cur.toString()); cur.setLength(0); }
            else cur.append(c);
        }
        out.add(cur.toString());
        return out.toArray(new String[0]);
    }
}
