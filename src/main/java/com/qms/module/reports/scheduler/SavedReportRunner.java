package com.qms.module.reports.scheduler;

import com.qms.common.util.ZoneIds;
import com.qms.module.reports.service.ReportManagerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the saved reports whose time has come. Looks every ten minutes, so one missed while the server was off runs later. */
@Slf4j
@Component
@RequiredArgsConstructor
public class SavedReportRunner {

    private final ReportManagerService reports;

    @Scheduled(cron = "${reports.saved.runner-cron:0 */10 * * * *}", zone = "${app.timezone:Asia/Kolkata}")
    public void tick() {
        int n = reports.runDue(ZoneIds.nowApp());
        if (n > 0) log.info("Scheduled reports run: {}", n);
    }
}
