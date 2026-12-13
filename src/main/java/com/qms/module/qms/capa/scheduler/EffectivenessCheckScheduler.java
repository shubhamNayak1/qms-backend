package com.qms.module.qms.capa.scheduler;

import com.qms.module.qms.capa.repository.CapaRepository;
import com.qms.module.qms.common.entity.QmsCapaAssessment;
import com.qms.module.qms.common.repository.QmsCapaAssessmentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * EffectivenessCheckScheduler — daily sweep that notices when a scheduled
 * CAPA effectiveness-check cycle has crossed its due_date without the
 * responsible dept filling it.
 *
 * <p>Design: the seed-at-closure flow (see QmsCapaAssessmentService.seed)
 * already creates one qms_capa_assessments row per cycle with a due_date.
 * This scheduler only flips the <code>overdue_flagged_at</code> field so
 * each overdue row is reported exactly once, no matter how often the job
 * runs. Idempotency is in the SQL: only rows whose overdue_flagged_at is
 * NULL are picked up.</p>
 *
 * <p>Cron default is 07:30 local server time — after the LMS overdue job
 * (07:00) and before the DMS expiry job (08:00) so the morning log tells
 * a clean compliance story.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EffectivenessCheckScheduler {

    private final QmsCapaAssessmentRepository assessmentRepository;
    private final CapaRepository              capaRepository;

    @Scheduled(cron = "${qms.ec.scheduler.cron:0 30 7 * * *}", zone = "${app.timezone:Asia/Kolkata}")
    @Transactional
    public void detectOverdueEffectivenessChecks() {
        LocalDate today = LocalDate.now(com.qms.common.util.ZoneIds.app());
        List<QmsCapaAssessment> dueRows = assessmentRepository.findDueOrOverdueUnflagged(today);

        if (dueRows.isEmpty()) {
            log.info("EC scheduler: no new overdue effectiveness checks today.");
            return;
        }

        LocalDateTime now = com.qms.common.util.ZoneIds.nowApp();
        for (QmsCapaAssessment row : dueRows) {
            row.setOverdueFlaggedAt(now);
            // Prefer the CAPA record number in the log so the operator can
            // open the record straight from the log line.
            String recordNumber = capaRepository.findById(row.getCapaId())
                    .map(c -> c.getRecordNumber())
                    .orElse("CAPA#" + row.getCapaId());
            log.warn("EC OVERDUE: {} — cycle {} was due {} (now {}d past)",
                    recordNumber,
                    row.getSequenceNo(),
                    row.getDueDate(),
                    today.toEpochDay() - row.getDueDate().toEpochDay());
        }
        assessmentRepository.saveAll(dueRows);
        log.info("EC scheduler: flagged {} newly-overdue assessment cycle(s).", dueRows.size());
    }
}
