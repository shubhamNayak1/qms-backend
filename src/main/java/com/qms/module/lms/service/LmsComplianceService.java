package com.qms.module.lms.service;

import com.qms.module.lms.dto.response.ComplianceDashboardResponse;
import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.enums.CertificateStatus;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.enums.ProgramStatus;
import com.qms.module.lms.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LmsComplianceService {

    private final EnrollmentRepository          enrollmentRepository;
    private final TrainingProgramRepository     programRepository;
    private final TrainingCertificateRepository certificateRepository;
    private final EnrollmentService             enrollmentService;
    private final CertificateService            certificateService;

    @Value("${lms.training.overdue-warning-days:7}")
    private int overdueWarningDays;

    /**
     * Block #15 — CSV export of every enrollment with its current compliance
     * status. Used by Audit → LMS and the Admin dashboard's "Export" button.
     */
    public byte[] exportCsv(String deptFilter) {
        var all = enrollmentRepository.findAll().stream()
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .filter(e -> deptFilter == null || deptFilter.isBlank()
                             || deptFilter.equalsIgnoreCase(e.getUserDepartment()))
                .toList();
        StringBuilder sb = new StringBuilder(1024);
        sb.append("id,userId,userName,userDepartment,programTitle,status,dueDate,completedAt\n");
        for (Enrollment e : all) {
            sb.append(e.getId()).append(',')
              .append(csv(e.getUserId())).append(',')
              .append(csv(e.getUserName())).append(',')
              .append(csv(e.getUserDepartment())).append(',')
              .append(csv(e.getProgram() == null ? "" : e.getProgram().getTitle())).append(',')
              .append(csv(e.getStatus())).append(',')
              .append(csv(e.getDueDate())).append(',')
              .append(csv(e.getCompletedAt()))
              .append('\n');
        }
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String csv(Object v) {
        if (v == null) return "";
        String s = v.toString();
        if (s.indexOf(',') < 0 && s.indexOf('"') < 0 && s.indexOf('\n') < 0) return s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    /**
     * Block #15 — per-user compliance score for the Profile page.
     * Returns (completed + waived) / non-cancelled on the given user's
     * enrollments. 0.0 when the user has no enrollments.
     */
    public double getUserComplianceScore(Long userId) {
        var mine = enrollmentRepository.findByUserIdAndIsDeletedFalse(userId);
        if (mine.isEmpty()) return 0.0;
        long nonCancelled = mine.stream().filter(e -> e.getStatus() != EnrollmentStatus.CANCELLED).count();
        if (nonCancelled == 0) return 0.0;
        long done = mine.stream().filter(e ->
                e.getStatus() == EnrollmentStatus.COMPLETED
             || e.getStatus() == EnrollmentStatus.WAIVED).count();
        return Math.round(done * 10000.0 / nonCancelled) / 100.0;
    }

    public ComplianceDashboardResponse getDashboard() {
        LocalDate today       = LocalDate.now();
        LocalDate warningDate = today.plusDays(overdueWarningDays);

        // ── Enrollment counts ─────────────────────────────────
        // Use countByIsDeletedFalse to exclude soft-deleted rows
        long total      = enrollmentRepository.countByIsDeletedFalse();
        // Bug fix: new enrollments use ALLOCATED, not the legacy ENROLLED status.
        // Count both together so old and new data are both represented.
        long allocated  = enrollmentRepository.countByStatusAndIsDeletedFalse(EnrollmentStatus.ALLOCATED)
                        + enrollmentRepository.countByStatusAndIsDeletedFalse(EnrollmentStatus.ENROLLED);
        long inProgress = enrollmentRepository.countByStatusAndIsDeletedFalse(EnrollmentStatus.IN_PROGRESS);
        long completed  = enrollmentRepository.countByStatusAndIsDeletedFalse(EnrollmentStatus.COMPLETED);
        long failed     = enrollmentRepository.countByStatusAndIsDeletedFalse(EnrollmentStatus.FAILED);
        long expired    = enrollmentRepository.countByStatusAndIsDeletedFalse(EnrollmentStatus.EXPIRED);
        long waived     = enrollmentRepository.countByStatusAndIsDeletedFalse(EnrollmentStatus.WAIVED);
        long cancelled  = enrollmentRepository.countByStatusAndIsDeletedFalse(EnrollmentStatus.CANCELLED);
        long retraining = enrollmentRepository.countByStatusAndIsDeletedFalse(EnrollmentStatus.RETRAINING);

        List<Enrollment> overdueList = enrollmentRepository.findOverdue(today);
        long overdueCount = overdueList.size();

        List<Enrollment> dueSoon = enrollmentRepository.findDueSoon(today, warningDate);

        // Compliance rate: (COMPLETED + WAIVED) / non-cancelled
        long nonCancelled = total - cancelled;
        double complianceRate = nonCancelled == 0 ? 0.0
                : Math.round((completed + waived) * 10000.0 / nonCancelled) / 100.0;

        // ── Program counts ────────────────────────────────────
        // Bug fix: count all non-deleted programs, not just ACTIVE+DRAFT
        long totalPrograms    = programRepository.countByIsDeletedFalse();
        long activePrograms   = programRepository.countByStatusAndIsDeletedFalse(ProgramStatus.ACTIVE);
        long mandatoryPrograms = programRepository.countByIsMandatoryTrueAndIsDeletedFalse();

        // ── Certificate counts ────────────────────────────────
        long activeCerts  = certificateRepository.findExpiringSoon(today, today.plusYears(10)).stream()
                .filter(c -> c.getStatus() == CertificateStatus.ACTIVE).count();
        long expiredCerts = certificateRepository.findLapsed(today).size();

        // ── Attention lists ───────────────────────────────────
        var expiringSoonCerts = certificateService.getExpiringSoon(overdueWarningDays);

        // ── Breakdowns: compliance per department and per program ──
        // (COMPLETED + WAIVED) / non-cancelled, same rule as the headline rate.
        java.util.Map<String, long[]> byDept = new java.util.TreeMap<>();
        java.util.Map<Long, Object[]> byProgram = new java.util.LinkedHashMap<>();
        for (Enrollment e : enrollmentRepository.findAll()) {
            if (Boolean.TRUE.equals(e.getIsDeleted()) || e.getStatus() == EnrollmentStatus.CANCELLED) continue;
            boolean done = e.getStatus() == EnrollmentStatus.COMPLETED || e.getStatus() == EnrollmentStatus.WAIVED;
            String dept = e.getUserDepartment() == null || e.getUserDepartment().isBlank() ? "No department" : e.getUserDepartment();
            long[] d = byDept.computeIfAbsent(dept, k -> new long[2]);
            d[0]++; if (done) d[1]++;
            var p = e.getProgram();
            Object[] pr = byProgram.computeIfAbsent(p.getId(), k -> new Object[]{p.getCode(), p.getTitle(), new long[2]});
            long[] pc = (long[]) pr[2];
            pc[0]++; if (done) pc[1]++;
        }
        java.util.Map<String, Double> deptRates = new java.util.LinkedHashMap<>();
        byDept.forEach((k, v) -> deptRates.put(k, Math.round(v[1] * 1000.0 / v[0]) / 10.0));
        List<ComplianceDashboardResponse.ProgramComplianceSummary> lowest = byProgram.entrySet().stream()
                .map(en -> {
                    long[] c = (long[]) en.getValue()[2];
                    return ComplianceDashboardResponse.ProgramComplianceSummary.builder()
                            .programId(en.getKey())
                            .programCode((String) en.getValue()[0])
                            .programTitle((String) en.getValue()[1])
                            .totalAssigned(c[0]).completed(c[1])
                            .complianceRate(Math.round(c[1] * 1000.0 / c[0]) / 10.0)
                            .build();
                })
                .sorted(java.util.Comparator.comparingDouble(ComplianceDashboardResponse.ProgramComplianceSummary::getComplianceRate))
                .limit(5).toList();

        return ComplianceDashboardResponse.builder()
                .generatedAt(LocalDateTime.now())
                .totalEnrollments(total)
                .allocatedCount(allocated)
                .inProgressCount(inProgress)
                .completedCount(completed)
                .failedCount(failed)
                .expiredCount(expired)
                .waivedCount(waived)
                .cancelledCount(cancelled)
                .retrainingCount(retraining)
                .overdueCount(overdueCount)
                .overallComplianceRate(complianceRate)
                .totalPrograms(totalPrograms)
                .activePrograms(activePrograms)
                .mandatoryPrograms(mandatoryPrograms)
                .activeCertificates(activeCerts)
                .expiredCertificates(expiredCerts)
                .overdueEnrollments(overdueList.stream()
                        .map(enrollmentService::toResponse).toList())
                .dueSoonEnrollments(dueSoon.stream()
                        .map(enrollmentService::toResponse).toList())
                .expiringSoonCertificates(expiringSoonCerts)
                .complianceByDepartment(deptRates)
                .lowestCompliancePrograms(lowest)
                .build();
    }
}
