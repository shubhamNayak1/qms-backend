package com.qms.module.reports.service;

import com.qms.common.exception.AppException;
import com.qms.module.reports.entity.ScheduledReport;
import com.qms.module.reports.entity.ScheduledReportRun;
import com.qms.module.reports.repository.ScheduledReportRepository;
import com.qms.module.reports.repository.ScheduledReportRunRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.qms.common.util.ZoneIds;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Block #21 — register, list, and fire user-configured scheduled reports.
 * The tick-level fire happens in ScheduledReportRunner; this service owns
 * next_run_at bookkeeping and a manual "run now" entrypoint.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScheduledReportService {

    private final ScheduledReportRepository    reportRepo;
    private final ScheduledReportRunRepository runRepo;

    @Transactional(readOnly = true)
    public List<ScheduledReport> list() {
        return reportRepo.findAllByIsDeletedFalseOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public List<ScheduledReportRun> runs(Long reportId) {
        return runRepo.findTop50ByScheduledReportIdAndIsDeletedFalseOrderByStartedAtDesc(reportId);
    }

    @Transactional
    public ScheduledReport save(ScheduledReport req) {
        validateCron(req.getCronExpression());
        ScheduledReport row = req.getId() == null ? new ScheduledReport()
                : reportRepo.findById(req.getId()).orElseThrow(() -> AppException.notFound("ScheduledReport", req.getId()));
        row.setName(req.getName());
        row.setReportType(req.getReportType());
        row.setCronExpression(req.getCronExpression());
        row.setRecipients(req.getRecipients());
        row.setParamsJson(req.getParamsJson());
        row.setEnabled(req.isEnabled());
        row.setNextRunAt(nextFireAfter(req.getCronExpression(), ZoneIds.nowApp()));
        return reportRepo.save(row);
    }

    @Transactional
    public void delete(Long id) {
        ScheduledReport r = reportRepo.findById(id).orElseThrow(() -> AppException.notFound("ScheduledReport", id));
        r.setIsDeleted(true);
        reportRepo.save(r);
    }

    /** Called by the runner once a fire is picked up; advances next_run_at. */
    @Transactional
    public ScheduledReportRun recordFire(ScheduledReport r) {
        LocalDateTime now = ZoneIds.nowApp();
        ScheduledReportRun run = ScheduledReportRun.builder()
                .scheduledReportId(r.getId())
                .startedAt(now)
                .status(ScheduledReportRun.Status.RUNNING)
                .build();
        run = runRepo.save(run);
        r.setLastRunAt(now);
        r.setNextRunAt(nextFireAfter(r.getCronExpression(), now));
        reportRepo.save(r);
        return run;
    }

    @Transactional
    public void completeFire(Long runId, String fileRef, String error) {
        ScheduledReportRun run = runRepo.findById(runId)
                .orElseThrow(() -> AppException.notFound("ScheduledReportRun", runId));
        run.setFinishedAt(ZoneIds.nowApp());
        run.setFileRef(fileRef);
        run.setErrorMessage(error);
        run.setStatus(error == null
                ? ScheduledReportRun.Status.DONE
                : ScheduledReportRun.Status.FAILED);
        runRepo.save(run);
    }

    // ── Cron helpers ──

    private static void validateCron(String expr) {
        if (expr == null || expr.isBlank()) throw AppException.badRequest("cronExpression is required.");
        try { CronExpression.parse(expr); }
        catch (IllegalArgumentException e) {
            throw AppException.badRequest("Invalid cron expression: " + e.getMessage());
        }
    }

    private static LocalDateTime nextFireAfter(String expr, LocalDateTime from) {
        return CronExpression.parse(expr).next(from.atZone(ZoneIds.app()))
                .toLocalDateTime();
    }
}
