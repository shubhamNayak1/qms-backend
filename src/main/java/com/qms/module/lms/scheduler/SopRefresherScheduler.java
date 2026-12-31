package com.qms.module.lms.scheduler;

import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.entity.TrainingProgram;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.repository.EnrollmentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Phase 4 Stage 8C (TM-33) — SOP refresher auto-scheduler.
 *
 * Runs once a day. For every TrainingProgram with a non-null
 * {@code refresherIntervalMonths}, finds users whose most-recent
 * COMPLETED enrollment is older than that window and no newer open
 * enrollment already exists for that (user, program). For each
 * candidate, creates a fresh ALLOCATED enrollment seeded with the
 * SOURCE = "REFRESHER" reason so audit trails can tell them apart
 * from manual assignments.
 *
 * Idempotent: the "no newer open enrollment" guard in the repository
 * query means re-running within the same day never creates duplicates.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SopRefresherScheduler {

    private final EnrollmentRepository enrollmentRepository;
    private final com.qms.module.lms.service.Retraining retraining;

    @Scheduled(cron = "${lms.scheduler.refresher-cron:0 15 7 * * *}",
               zone = "${app.timezone:Asia/Kolkata}")
    @Transactional
    public void scheduleRefreshers() {
        List<Enrollment> candidates = enrollmentRepository.findRefresherCandidates();
        if (candidates.isEmpty()) {
            log.debug("TM-33 refresher scan: no candidates today");
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        int created = 0;
        for (Enrollment last : candidates) {
            TrainingProgram p = last.getProgram();
            if (p == null || p.getRefresherIntervalMonths() == null) continue;

            LocalDateTime due = last.getCompletedAt().plusMonths(p.getRefresherIntervalMonths());
            if (due.isAfter(now)) continue; // not yet due

            if (!retraining.wanted(last)) continue;
            retraining.repeat(last, "Refresher, every " + p.getRefresherIntervalMonths() + " months");
            created++;
            log.info("TM-33 refresher created: userId={} programCode={} lastCompletedAt={}",
                    last.getUserId(),
                    p.getCode(),
                    last.getCompletedAt());
        }
        log.info("TM-33 refresher scan: scanned {}, created {}", candidates.size(), created);
    }
}
