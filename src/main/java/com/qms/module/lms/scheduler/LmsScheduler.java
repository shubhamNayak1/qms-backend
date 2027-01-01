package com.qms.module.lms.scheduler;

import com.qms.module.lms.notify.TrainingMails;
import com.qms.module.lms.service.CertificateService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled jobs for LMS lifecycle management.
 *
 * Jobs:
 *  1. Reminders (daily 07:00) — training due soon or overdue, certificates about to expire
 *  2. Certificate expiry (daily 08:00) — expires lapsed certificates and their enrollments
 */
@Component
@RequiredArgsConstructor
public class LmsScheduler {

    private final CertificateService   certificateService;
    private final com.qms.module.lms.plan.JobRoleService jobRoles;
    private final TrainingMails        mails;

    /** Reminders before and after the due date. */
    @Scheduled(cron = "${lms.scheduler.overdue-cron:0 0 7 * * *}", zone = "${app.timezone:Asia/Kolkata}")
    public void remind() { mails.remind(); }

    // ─────────────────────────────────────────────────────────
    // 2. Certificate & enrollment expiry
    // ─────────────────────────────────────────────────────────

    @Scheduled(cron = "${lms.scheduler.expiry-cron:0 0 8 * * *}", zone = "${app.timezone:Asia/Kolkata}")
    public void expireLapsedCertificates() {
        certificateService.expireLapsed();
        jobRoles.assignMissing(null);   // new people and new requirements
    }
}
