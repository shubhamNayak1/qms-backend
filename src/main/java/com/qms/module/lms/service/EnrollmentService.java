package com.qms.module.lms.service;

import com.qms.common.exception.AppException;
import com.qms.common.response.PageResponse;
import com.qms.module.lms.dto.request.BulkEnrollmentRequest;
import com.qms.module.lms.dto.request.ContentProgressRequest;
import com.qms.module.lms.dto.request.EnrollmentRequest;
import com.qms.module.lms.dto.request.WaiverRequest;
import com.qms.module.lms.dto.response.EnrollmentResponse;
import com.qms.module.lms.entity.ContentProgress;
import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.entity.ProgramContent;
import com.qms.module.lms.entity.TrainingProgram;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.enums.TrainingType;
import com.qms.module.lms.enums.ProgramStatus;
import com.qms.module.lms.repository.ContentProgressRepository;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.lms.repository.TrainingProgramRepository;
import com.qms.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.audit.service.AuditValueSerializer;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EnrollmentService {

    private final org.springframework.context.ApplicationEventPublisher events;
    private final EnrollmentRepository      enrollmentRepository;
    private final TrainingProgramRepository programRepository;
    private final ContentProgressRepository progressRepository;
    private final CertificateService        certificateService;
    private final com.qms.module.lms.repository.AssessmentAttemptRepository attempts;
    private final com.qms.module.lms.repository.ComplianceSubmissionRepository submissions;
    private final com.qms.module.user.repository.UserRepository userRepository;
    private final AuditValueSerializer      auditSerializer;

    // ── Queries ──────────────────────────────────────────────

    public PageResponse<EnrollmentResponse> search(Long userId, Long programId,
                                                    EnrollmentStatus status, String department,
                                                    Boolean overdue, int page, int size) {
        return PageResponse.of(
                enrollmentRepository.search(userId, programId, status, department, overdue,
                        PageRequest.of(page, size, Sort.by("createdAt").descending()))
                        .map(this::toResponse));
    }

    public EnrollmentResponse getById(Long id) {
        return toResponseWithProgress(findById(id));
    }

    public List<EnrollmentResponse> getMyEnrollments() {
        Long userId = currentUserId();
        if (userId == null) throw AppException.forbidden("Cannot determine current user");
        return enrollmentRepository.findByUserIdAndIsDeletedFalse(userId)
                .stream().map(this::toResponse).toList();
    }

    // ── Enroll ───────────────────────────────────────────────

    @Audited(action = AuditAction.TRAINING_ASSIGNED, module = AuditModule.TRAINING, entityType = "Enrollment", description = "Enrollment record created")
    @Transactional
    public EnrollmentResponse enroll(EnrollmentRequest req) {
        return doEnroll(req.getProgramId(), req.getUserId(), null, null,
                req.getDueDate(), req.getAssignmentReason());
    }

    @Audited(action = AuditAction.TRAINING_ASSIGNED, module = AuditModule.TRAINING, entityType = "Enrollment", description = "Enrollment record created")
    @Transactional
    public List<EnrollmentResponse> bulkEnroll(BulkEnrollmentRequest req) {
        // Pre-validate program exists and status is valid BEFORE the loop.
        // Without this, every user gets silently skipped and the response is [].
        TrainingProgram program = programRepository.findByIdAndIsDeletedFalse(req.getProgramId())
                .orElseThrow(() -> AppException.notFound("Training Program", req.getProgramId()));
        if (program.getStatus() != ProgramStatus.ACTIVE
                && program.getStatus() != ProgramStatus.PLANNED) {
            throw AppException.badRequest(
                    "Cannot bulk enroll in a " + program.getStatus()
                    + " program. Program must be ACTIVE or PLANNED first.");
        }
        if (req.getUserIds() == null || req.getUserIds().isEmpty()) {
            throw AppException.badRequest("userIds list must not be empty");
        }

        String assignedBy = currentUsername();
        List<EnrollmentResponse> results = new ArrayList<>();
        List<Long> skipped = new ArrayList<>();

        for (Long userId : req.getUserIds()) {
            try {
                results.add(doEnroll(req.getProgramId(), userId, null, assignedBy,
                        req.getDueDate(), req.getAssignmentReason()));
            } catch (AppException e) {
                // Only skip per-user errors (e.g. already enrolled). Program errors already thrown above.
                skipped.add(userId);
                log.warn("Skipping userId={} in bulk enroll: {}", userId, e.getMessage());
            }
        }
        log.info("Bulk enrollment: programId={} — {}/{} enrolled, {} skipped",
                req.getProgramId(), results.size(), req.getUserIds().size(), skipped.size());
        return results;
    }

    private EnrollmentResponse doEnroll(Long programId, Long userId,
                                         Long assignedById, String assignedByName,
                                         LocalDate dueDate, String reason) {
        TrainingProgram program = programRepository.findByIdAndIsDeletedFalse(programId)
                .orElseThrow(() -> AppException.notFound("Training Program", programId));

        if (program.getStatus() != ProgramStatus.ACTIVE
                && program.getStatus() != ProgramStatus.PLANNED) {
            throw AppException.badRequest(
                    "Cannot enroll in a " + program.getStatus() + " program. Must be ACTIVE or PLANNED.");
        }

        // Prevent duplicate active enrollment (allow re-enroll after CANCELLED, EXPIRED, RETRAINING)
        enrollmentRepository.findFirstByUserIdAndProgram_IdAndIsDeletedFalseOrderByIdDesc(userId, programId)
                .ifPresent(existing -> {
                    if (existing.getStatus() != EnrollmentStatus.CANCELLED
                            && existing.getStatus() != EnrollmentStatus.EXPIRED
                            && existing.getStatus() != EnrollmentStatus.RETRAINING) {
                        throw AppException.conflict(
                                "User " + userId + " is already enrolled in program " + programId
                                + " with status " + existing.getStatus());
                    }
                });

        var trainee = userRepository.findByIdAndIsDeletedFalse(userId)
                .orElseThrow(() -> AppException.notFound("User", userId));

        LocalDate deadline = dueDate;
        if (deadline == null && program.getCompletionDeadlineDays() != null) {
            deadline = LocalDate.now().plusDays(program.getCompletionDeadlineDays());
        }

        Enrollment enrollment = Enrollment.builder()
                .userId(userId)
                .userName(trainee.getFullName())
                .userEmail(trainee.getEmail())
                .userDepartment(trainee.getDepartment())
                .program(program)
                .status(EnrollmentStatus.ALLOCATED)
                .dueDate(deadline)
                .assignedById(assignedById)
                .assignedByName(assignedByName != null ? assignedByName : currentUsername())
                .assignmentReason(reason)
                .progressPercent(0)
                .attemptsUsed(0)
                .build();

        Enrollment saved = enrollmentRepository.save(enrollment);
        events.publishEvent(new com.qms.module.lms.notify.TrainingAssigned(saved.getId()));
        log.info("Enrolled userId={} in programId={} (ALLOCATED)", userId, programId);
        return toResponse(saved);
    }

    // ── Department-wise enrollment ────────────────────────────

    @Audited(action = AuditAction.TRAINING_ASSIGNED, module = AuditModule.TRAINING, entityType = "Enrollment", description = "Department-wise enrollment created")
    @Transactional
    public List<EnrollmentResponse> enrollByDepartment(Long programId, String department,
                                                        LocalDate dueDate, String reason) {
        TrainingProgram program = programRepository.findByIdAndIsDeletedFalse(programId)
                .orElseThrow(() -> AppException.notFound("Training Program", programId));

        if (program.getStatus() != ProgramStatus.ACTIVE
                && program.getStatus() != ProgramStatus.PLANNED) {
            throw AppException.badRequest(
                    "Cannot enroll in a " + program.getStatus() + " program");
        }

        // Find all users in the given department from existing enrollments that may be in other programs,
        // or just use department string as discriminator and create enrollments for each user.
        // For now, this stores the department so the frontend sends explicit userIds after department lookup.
        // Instead, we create a "department placeholder" — caller must send userIds after lookup.
        throw AppException.badRequest(
                "Use POST /bulk with user IDs from department lookup. " +
                "Filter users by department in your user service, then call bulk enroll.");
    }

    // ── Approve allocation (sets program ACTIVE) ──────────────

    @Audited(action = AuditAction.APPROVE, module = AuditModule.TRAINING, entityType = "TrainingProgram",
             entityIdArgIndex = 0, description = "Allocation approved — program activated to ACTIVE")
    @Transactional
    public void approveAllocation(Long programId) {
        TrainingProgram program = programRepository.findByIdAndIsDeletedFalse(programId)
                .orElseThrow(() -> AppException.notFound("Training Program", programId));
        if (program.getStatus() != ProgramStatus.PLANNED) {
            throw AppException.badRequest(
                    "Allocation can only be approved for PLANNED programs. Current: " + program.getStatus());
        }
        program.setStatus(ProgramStatus.ACTIVE);
        programRepository.save(program);
        log.info("Allocation approved for programId={} by {}", programId, currentUsername());
    }

    // ── Progress tracking ────────────────────────────────────

    @Audited(action = AuditAction.UPDATE, module = AuditModule.TRAINING, entityType = "Enrollment", entityIdArgIndex = 0)
    @Transactional
    public EnrollmentResponse updateProgress(Long enrollmentId, ContentProgressRequest req) {
        Enrollment enrollment = findById(enrollmentId);
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(toResponse(enrollment)))
                .build());
        assertNotTerminal(enrollment);

        // Start the enrollment if first time accessing
        if (enrollment.getStatus() == EnrollmentStatus.ENROLLED
                || enrollment.getStatus() == EnrollmentStatus.ALLOCATED && selfPaced(enrollment.getProgram())) {
            begin(enrollment);
        }

        // Upsert ContentProgress
        ContentProgress progress = progressRepository
                .findByEnrollment_IdAndContent_Id(enrollmentId, req.getContentId())
                .orElseGet(() -> {
                    ProgramContent content = enrollment.getProgram().getContents().stream()
                            .filter(c -> c.getId().equals(req.getContentId()))
                            .findFirst()
                            .orElseThrow(() -> AppException.notFound("Content item", req.getContentId()));
                    return ContentProgress.builder()
                            .enrollment(enrollment).content(content)
                            .firstAccessedAt(LocalDateTime.now())
                            .build();
                });

        progress.setLastAccessedAt(LocalDateTime.now());
        if (req.getViewPercent() != null) {
            progress.setViewPercent(Math.max(progress.getViewPercent(), req.getViewPercent()));
        }
        if (Boolean.TRUE.equals(req.getAcknowledged())) {
            progress.setAcknowledged(true);
        }
        if (req.getSessionTimeSeconds() != null) {
            progress.setTimeSpentSeconds(progress.getTimeSpentSeconds() + req.getSessionTimeSeconds());
        }
        // Auto-complete when 100% viewed or acknowledged
        if (!progress.getIsCompleted()
                && (Integer.valueOf(100).equals(progress.getViewPercent())
                    || Boolean.TRUE.equals(progress.getAcknowledged()))) {
            progress.markCompleted();
        }
        progressRepository.save(progress);

        // Recalculate overall enrollment progress
        recalculateProgress(enrollment);
        return toResponseWithProgress(enrollmentRepository.save(enrollment));
    }

    /** Starts a training the trainee does on their own; a classroom training starts with the attendance. */
    @Audited(action = AuditAction.TRAINING_STARTED, module = AuditModule.TRAINING, entityType = "Enrollment",
             entityIdArgIndex = 0, description = "Self-study training started")
    @Transactional
    public EnrollmentResponse start(Long enrollmentId) {
        Enrollment e = findById(enrollmentId);
        if (e.getStatus() != EnrollmentStatus.ALLOCATED && e.getStatus() != EnrollmentStatus.ENROLLED)
            throw AppException.badRequest("This training is already started.");
        if (!selfPaced(e.getProgram()))
            throw AppException.badRequest("This training starts when your attendance at a session is marked.");
        requireReleased(e.getProgram());
        begin(e);
        return toResponseWithProgress(enrollmentRepository.save(e));
    }

    /** While a program is revised, its trainees wait for the approved version. */
    private static void requireReleased(TrainingProgram p) {
        if (p.isEditable() || p.getStatus() == ProgramStatus.UNDER_REVIEW)
            throw AppException.badRequest("This training is being revised. You can go on when it is approved again.");
    }

    private static void begin(Enrollment e) {
        e.setStatus(EnrollmentStatus.IN_PROGRESS);
        e.setStartedAt(LocalDateTime.now());
    }

    /** Done alone: self-study, or a kind that needs no class and has no session planned. */
    static boolean selfPaced(TrainingProgram p) {
        return p.getTrainingType() == TrainingType.SELF
                || p.getTrainingType() != TrainingType.SCHEDULED && p.getTrainingType() != TrainingType.INDUCTION
                   && p.getSessions().isEmpty();
    }

    /** The exam comes after the class and after reading everything that must be read. */
    void requireReadyForExam(Enrollment e) {
        requireReleased(e.getProgram());
        if (examPassed(e)) throw AppException.badRequest("You have already passed this exam.");
        if ((e.getStatus() == EnrollmentStatus.ALLOCATED || e.getStatus() == EnrollmentStatus.ENROLLED) && !selfPaced(e.getProgram()))
            throw AppException.badRequest("Your attendance must be marked before you can take the exam.");
        if (!contentDone(e))
            throw AppException.badRequest("Read all required training material before you take the exam.");
    }

    /** Learned at the workplace: somebody who knows the work checks it before it counts. */
    public static boolean onTheJob(TrainingProgram p) {
        return p.getTrainingType() == TrainingType.OTJ
                || p.getTrainingType() != TrainingType.INDUCTION && p.getTrainingSubType() == com.qms.module.lms.enums.TrainingSubType.OJT;
    }

    private static boolean hasExam(TrainingProgram p) {
        return Boolean.TRUE.equals(p.getAssessmentRequired()) || Boolean.TRUE.equals(p.getExamEnabled());
    }

    private boolean examPassed(Enrollment e) {
        return attempts.existsByEnrollment_IdAndStatus(e.getId(), com.qms.module.lms.enums.AssessmentStatus.PASSED);
    }

    /** An exam is still to be passed. */
    boolean examOpen(Enrollment e) { return hasExam(e.getProgram()) && !examPassed(e); }

    /** The practical check comes last. */
    public void requireReadyForCheck(Enrollment e) {
        requireReleased(e.getProgram());
        if (!contentDone(e)) throw AppException.badRequest("Read all required training material first.");
        if (examOpen(e)) throw AppException.badRequest("Pass the exam first.");
    }

    /** Hands the training to somebody else and tells them. */
    @Transactional
    public void handTo(Enrollment e, EnrollmentStatus next) {
        e.setStatus(next);
        enrollmentRepository.save(e);
        events.publishEvent(new com.qms.module.lms.notify.TrainingWaits(e.getId()));
    }

    /**
     * After a passed exam: does somebody else have to look at the training before it is complete?
     * An induction goes to HR and then QA; on-the-job training waits for the practical check.
     */
    boolean checkFollows(Enrollment e, Integer score) {
        if (onTheJob(e.getProgram())) return true;
        if (e.getProgram().getTrainingType() != TrainingType.INDUCTION) return false;
        var sent = submissions.findByEnrollment_Id(e.getId()).orElse(null);
        if (sent != null && sent.getStatus() == com.qms.module.lms.enums.ComplianceStatus.PENDING) return true;   // the coordinator reads the evidence first
        if (sent == null) {
            submissions.save(com.qms.module.lms.entity.ComplianceSubmission.builder().enrollment(e)
                    .qnaAnswers("[{\"question\":\"Exam\",\"answer\":\"Exam passed with " + score + " %\"}]").status(com.qms.module.lms.enums.ComplianceStatus.PENDING).build());
            e.setComplianceSubmittedAt(LocalDateTime.now());
        }
        handTo(e, EnrollmentStatus.PENDING_HR_REVIEW);
        return true;
    }

    private boolean contentDone(Enrollment e) {
        java.util.Set<Long> done = progressRepository.findByEnrollment_IdOrderByContent_DisplayOrderAsc(e.getId()).stream()
                .filter(cp -> Boolean.TRUE.equals(cp.getIsCompleted())).map(cp -> cp.getContent().getId())
                .collect(java.util.stream.Collectors.toSet());
        return e.getProgram().getContents().stream().filter(ProgramContent::getIsRequired)
                .allMatch(c -> done.contains(c.getId()));
    }

    /** Finishes a started training when all is read and neither an exam, a practical check nor a review of an induction follows. */
    void completeIfNothingFollows(Enrollment e) {
        TrainingProgram p = e.getProgram();
        if (e.getStatus() == EnrollmentStatus.IN_PROGRESS && !hasExam(p) && !onTheJob(p) && p.getTrainingType() != TrainingType.INDUCTION
                && p.getContents().stream().anyMatch(ProgramContent::getIsRequired) && contentDone(e)) {
            completeEnrollment(e, null);
        }
    }

    // ── Waiver ───────────────────────────────────────────────

    @Audited(action = AuditAction.UPDATE, module = AuditModule.TRAINING, entityType = "Enrollment", entityIdArgIndex = 0)
    @Transactional
    public EnrollmentResponse grantWaiver(Long enrollmentId, WaiverRequest req) {
        Enrollment enrollment = findById(enrollmentId);
        requireOpen(enrollment);
        if (enrollment.getUserId().equals(currentUserId())) throw AppException.forbidden("You cannot excuse yourself from a training.");
        enrollment.setStatus(EnrollmentStatus.WAIVED);
        enrollment.setWaiverReason(req.getReason());
        enrollment.setWaivedByName(currentUsername());
        enrollment.setWaivedAt(LocalDateTime.now());
        log.info("Waiver granted for enrollmentId={} by {}", enrollmentId, currentUsername());
        return toResponse(enrollmentRepository.save(enrollment));
    }

    /** A failed training counts as open while there are exam tries left; everything finished stays as it is. */
    private static void requireOpen(Enrollment e) {
        if (!Retraining.OPEN.contains(e.getStatus()) && e.getStatus() != EnrollmentStatus.FAILED)
            throw AppException.badRequest("This training is finished and can no longer be changed.");
    }

    // ── Cancel ───────────────────────────────────────────────

    @Audited(action = AuditAction.CANCEL, module = AuditModule.TRAINING, entityType = "Enrollment", entityIdArgIndex = 0)
    @Transactional
    public EnrollmentResponse cancel(Long enrollmentId, String reason) {
        Enrollment enrollment = findById(enrollmentId);
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(toResponse(enrollment)))
                .build());
        requireOpen(enrollment);
        if (reason == null || reason.isBlank()) throw AppException.badRequest("Give a reason.");
        if (enrollment.getUserId().equals(currentUserId())) throw AppException.forbidden("You cannot cancel your own training.");
        enrollment.setStatus(EnrollmentStatus.CANCELLED);
        enrollment.setCancelReason(reason.trim());
        enrollment.setCancelledByName(currentUsername());
        enrollment.setCancelledAt(LocalDateTime.now());
        log.info("Enrollment {} cancelled", enrollmentId);
        return toResponse(enrollmentRepository.save(enrollment));
    }

    // ── Internal completion trigger ───────────────────────────

    /**
     * Called by AssessmentService after a passing attempt, or directly if no assessment required.
     * Marks enrollment COMPLETED, issues certificate, updates all completion timestamps.
     */
    @Audited(action = AuditAction.TRAINING_COMPLETED, module = AuditModule.TRAINING, entityType = "Enrollment", description = "Enrollment completed")
    @Transactional
    public void completeEnrollment(Enrollment enrollment, Integer finalScore) {
        enrollment.setStatus(EnrollmentStatus.COMPLETED);
        enrollment.setCompletedAt(LocalDateTime.now());
        enrollment.setProgressPercent(100);
        if (finalScore != null) enrollment.setLastScore(finalScore);
        enrollmentRepository.save(enrollment);

        // Issue certificate
        certificateService.issue(enrollment, finalScore);
        log.info("Enrollment {} completed for userId={}", enrollment.getId(), enrollment.getUserId());
    }

    // ── Helpers ──────────────────────────────────────────────

    Enrollment findById(Long id) {
        return enrollmentRepository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Enrollment", id));
    }

    private void recalculateProgress(Enrollment enrollment) {
        List<ProgramContent> required = enrollment.getProgram().getContents().stream()
                .filter(ProgramContent::getIsRequired).toList();
        if (required.isEmpty()) {
            enrollment.setProgressPercent(100);
            return;
        }
        long done = progressRepository.countByEnrollment_IdAndIsCompletedTrue(enrollment.getId());
        int percent = (int) Math.round(done * 100.0 / required.size());
        enrollment.setProgressPercent(Math.min(percent, 100));

        completeIfNothingFollows(enrollment);
    }

    private void assertNotTerminal(Enrollment e) {
        if (e.getStatus() == EnrollmentStatus.COMPLETED
                || e.getStatus() == EnrollmentStatus.CANCELLED
                || e.getStatus() == EnrollmentStatus.WAIVED) {
            throw AppException.badRequest("Cannot update progress on a " + e.getStatus() + " enrollment");
        }
    }

    private Long currentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return null;
        try {
            return (Long) auth.getPrincipal().getClass().getMethod("getId").invoke(auth.getPrincipal());
        } catch (Exception e) { return null; }
    }

    private String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "SYSTEM";
    }

    EnrollmentResponse toResponse(Enrollment e) {
        return EnrollmentResponse.builder()
                .id(e.getId()).userId(e.getUserId()).userName(e.getUserName())
                .userEmail(e.getUserEmail()).userDepartment(e.getUserDepartment())
                .programId(e.getProgram() != null ? e.getProgram().getId() : null)
                .programCode(e.getProgram() != null ? e.getProgram().getCode() : null)
                .programTitle(e.getProgram() != null ? e.getProgram().getTitle() : null)
                .trainingType(e.getProgram() != null ? e.getProgram().getTrainingType() : null)
                .maxAttempts(e.getProgram() != null ? e.getProgram().getMaxAttempts() : null)
                .examEnabled(e.getProgram() != null && Boolean.TRUE.equals(e.getProgram().getExamEnabled()))
                .onTheJob(e.getProgram() != null && onTheJob(e.getProgram()))
                .examPassed(e.getProgram() != null && onTheJob(e.getProgram()) && hasExam(e.getProgram()) && examPassed(e))
                .mandatory(e.getProgram() != null && Boolean.TRUE.equals(e.getProgram().getIsMandatory()))
                .selfPaced(e.getProgram() != null && selfPaced(e.getProgram()))
                .materials(e.getProgram() == null ? 0 : e.getProgram().getContents().size())
                .status(e.getStatus()).dueDate(e.getDueDate())
                .startedAt(e.getStartedAt()).completedAt(e.getCompletedAt())
                .progressPercent(e.getProgressPercent())
                .attemptsUsed(e.getAttemptsUsed()).lastScore(e.getLastScore())
                .assignedByName(e.getAssignedByName()).assignmentReason(e.getAssignmentReason())
                .waiverReason(e.getWaiverReason()).waivedByName(e.getWaivedByName())
                .cancelReason(e.getCancelReason()).cancelledByName(e.getCancelledByName())
                .attendanceMarked(e.getAttendanceMarked())
                .attendanceDate(e.getAttendanceDate())
                .complianceSubmittedAt(e.getComplianceSubmittedAt())
                .complianceReviewedAt(e.getComplianceReviewedAt())
                .complianceReviewedBy(e.getComplianceReviewedBy())
                .retrainingOfEnrollmentId(e.getRetrainingOfEnrollmentId())
                .coachingOpen(Boolean.TRUE.equals(e.getCoachingNeeded()) && e.getCoachedAt() == null)
                .coachedAt(e.getCoachedAt()).coachedBy(e.getCoachedBy()).coachingNote(e.getCoachingNote())
                .overdue(e.isOverdue()).compliant(e.isCompliant())
                .createdAt(e.getCreatedAt()).updatedAt(e.getUpdatedAt())
                .build();
    }

    private EnrollmentResponse toResponseWithProgress(Enrollment e) {
        List<EnrollmentResponse.ContentProgressSummary> progressSummary =
                progressRepository.findByEnrollment_IdOrderByContent_DisplayOrderAsc(e.getId())
                        .stream()
                        .map(cp -> EnrollmentResponse.ContentProgressSummary.builder()
                                .contentId(cp.getContent().getId())
                                .contentTitle(cp.getContent().getTitle())
                                .contentType(cp.getContent().getContentType().name())
                                .isCompleted(cp.getIsCompleted()).acknowledged(cp.getAcknowledged())
                                .viewPercent(cp.getViewPercent())
                                .displayOrder(cp.getContent().getDisplayOrder())
                                .isRequired(cp.getContent().getIsRequired())
                                .build())
                        .toList();

        EnrollmentResponse resp = toResponse(e);
        resp.setContentProgress(progressSummary);
        if (e.getCertificate() != null) {
            resp.setCertificate(certificateService.toResponse(e.getCertificate()));
        }
        return resp;
    }
}
