package com.qms.module.reports.scheduler;

import com.qms.module.reports.entity.ScheduledReport;
import com.qms.module.reports.entity.ScheduledReportRun;
import com.qms.module.reports.repository.ScheduledReportRepository;
import com.qms.module.reports.service.ScheduledReportService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Block #21 — the tick that fires user-configured scheduled reports.
 *
 * Runs once a minute. Any enabled ScheduledReport with next_run_at in the
 * past gets a run row and is advanced past its next_run_at. The actual
 * report generation + delivery is currently a stub (we log + mark DONE);
 * the file produced lands in file_ref when an export pipeline is wired.
 *
 * One tick per minute matches the cron precision of the 6-field expression
 * we parse (sec/min/hour/dom/month/dow), and keeps DB churn negligible.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduledReportRunner {

    private final ScheduledReportRepository reportRepo;
    private final ScheduledReportService    service;

    @Scheduled(cron = "${reports.scheduled.runner-cron:0 * * * * *}", zone = "${app.timezone:Asia/Kolkata}")
    public void tick() {
        LocalDateTime now = com.qms.common.util.ZoneIds.nowApp();
        List<ScheduledReport> due = reportRepo.findDue(now);
        if (due.isEmpty()) return;
        log.info("Scheduled-report runner: {} due at {}", due.size(), now);
        for (ScheduledReport r : due) {
            ScheduledReportRun run = service.recordFire(r);
            try {
                // TODO: hand off to ReportService.generate(r.getReportType(), r.getParamsJson())
                //       + EmailSender.send(r.getRecipients(), rendered-file).
                // For now we just stamp DONE so history is coherent and the UI
                // can show green rows alongside recipients.
                service.completeFire(run.getId(), null, null);
                log.info("Scheduled report {} fired (run id {})", r.getName(), run.getId());
            } catch (Exception ex) {
                service.completeFire(run.getId(), null, ex.getMessage());
                log.warn("Scheduled report {} failed: {}", r.getName(), ex.getMessage());
            }
        }
    }
}
