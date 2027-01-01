package com.qms.module.lms.service;

import com.qms.common.util.ZoneIds;
import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.enums.ProgramStatus;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;

/** Gives a person the same course again: exam failed, evidence refused, certificate run out or taken back, refresher due. */
@Slf4j
@Component
@RequiredArgsConstructor
public class Retraining {

    /** Still to be finished. */
    public static final Set<EnrollmentStatus> OPEN = EnumSet.of(EnrollmentStatus.ENROLLED, EnrollmentStatus.ALLOCATED,
            EnrollmentStatus.IN_PROGRESS, EnrollmentStatus.PENDING_REVIEW, EnrollmentStatus.PENDING_HR_REVIEW,
            EnrollmentStatus.PENDING_QA_APPROVAL);

    private final EnrollmentRepository enrollments;
    private final UserRepository users;
    private final org.springframework.context.ApplicationEventPublisher events;

    /** Closes the old training with {@code oldStatus} and assigns the course anew. */
    public Enrollment closeAndRepeat(Enrollment old, EnrollmentStatus oldStatus, String reason) {
        old.setStatus(oldStatus);
        enrollments.saveAndFlush(old);   // before the new one: only one open training per person and course
        return repeat(old, reason);
    }

    public Enrollment repeat(Enrollment old, String reason) {
        Integer days = old.getProgram().getCompletionDeadlineDays();
        Enrollment again = enrollments.save(Enrollment.builder()
                .userId(old.getUserId()).userName(old.getUserName())
                .userEmail(old.getUserEmail()).userDepartment(old.getUserDepartment())
                .program(old.getProgram())
                .status(EnrollmentStatus.ALLOCATED)
                .retrainingOfEnrollmentId(old.getId())
                .assignedByName("SYSTEM").assignmentReason(reason)
                .dueDate(days == null ? null : LocalDate.now(ZoneIds.app()).plusDays(days))
                .progressPercent(0).attemptsUsed(0)
                .build());
        events.publishEvent(new com.qms.module.lms.notify.TrainingAssigned(again.getId()));
        log.info("Training repeated: userId={} program={} reason={}", old.getUserId(), old.getProgram().getCode(), reason);
        return again;
    }

    /** Whether it makes sense to assign it again: the course still runs, the person still works here and has it not open already. */
    public boolean wanted(Enrollment old) {
        return old.getProgram() != null && old.getProgram().getStatus() == ProgramStatus.ACTIVE
                && users.findByIdAndIsDeletedFalse(old.getUserId()).filter(u -> Boolean.TRUE.equals(u.getIsActive())).isPresent()
                && enrollments.findByUserIdAndIsDeletedFalse(old.getUserId()).stream()
                        .noneMatch(e -> e.getProgram().getId().equals(old.getProgram().getId())
                                && (OPEN.contains(e.getStatus()) || e.getId() > old.getId() && e.getStatus() == EnrollmentStatus.COMPLETED));
    }
}
