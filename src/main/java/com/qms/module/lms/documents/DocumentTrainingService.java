package com.qms.module.lms.documents;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.entity.TrainingProgram;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.enums.ProgramStatus;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.lms.repository.TrainingProgramRepository;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/** The one place where training and documents meet: a new version of a document starts its courses again. */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentTrainingService {

    private final TrainingProgramRepository programs;
    private final EnrollmentRepository      enrollments;
    private final DocumentRepository        documents;
    private final DocumentAccessService     documentAccess;
    private final UserRepository            users;

    public record Course(Long id, String code, String title, String status) {}

    /** Points the course to the new version and gives everyone who finished it a new training. */
    @Audited(action = AuditAction.TRAINING_ASSIGNED, module = AuditModule.TRAINING, entityType = "TrainingProgram", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void newVersion(Long programId, Long documentId) {
        TrainingProgram p = programs.findById(programId).orElseThrow(() -> AppException.notFound("Training Program", programId));
        Document d = documents.findById(documentId).orElseThrow(() -> AppException.notFound("Document", documentId));
        String name = d.getDocNumber() + " v" + d.getVersion();
        boolean again = p.getContents().stream().anyMatch(c -> d.getDocNumber().equals(c.getDmsDocNumber()));
        for (var c : p.getContents()) {
            if (!d.getDocNumber().equals(c.getDmsDocNumber())) continue;
            c.setDmsDocumentId(d.getId());
            c.setDmsDocVersion(d.getVersion());
        }
        for (var l : p.getDocumentLinks()) {
            if (!d.getDocNumber().equals(l.getDmsDocNumber())) continue;
            l.setDmsDocumentId(d.getId());
            l.setDmsDocVersion(d.getVersion());
            l.setDmsDocTitle(d.getTitle());
            again |= Boolean.TRUE.equals(l.getTriggerReviewOnUpdate());
        }
        programs.save(p);
        int started = 0;
        if (again && p.getStatus() == ProgramStatus.ACTIVE) {
            for (Enrollment last : enrollments.findLatestCompleted(programId)) {
                if (users.findById(last.getUserId()).filter(u -> Boolean.TRUE.equals(u.getIsActive()) && !Boolean.TRUE.equals(u.getIsDeleted())).isEmpty()) continue;
                enrollments.save(Enrollment.builder().userId(last.getUserId()).userName(last.getUserName()).userEmail(last.getUserEmail()).userDepartment(last.getUserDepartment())
                        .program(p).status(EnrollmentStatus.ALLOCATED).assignedByName("SYSTEM").assignmentReason("New version of a document: " + name)
                        .dueDate(p.getCompletionDeadlineDays() == null ? null : LocalDate.now(ZoneIds.app()).plusDays(p.getCompletionDeadlineDays()))
                        .progressPercent(0).attemptsUsed(0).build());
                started++;
            }
        }
        log.info("{} is effective: course {} now uses it, {} trainings started again", name, p.getCode(), started);
        AuditContextHolder.set(AuditContext.builder().entityId(programId).description(p.getCode() + " now uses " + name
                + (started == 0 ? "" : started == 1 ? ". 1 person is trained again" : ". " + started + " people are trained again")).build());
    }

    @Transactional(readOnly = true)
    public List<Long> coursesWith(Long documentId) {
        return documents.findById(documentId).map(d -> programs.findUsingDocument(d.getDocNumber()).stream().map(TrainingProgram::getId).toList()).orElse(List.of());
    }

    @Transactional(readOnly = true)
    public List<Course> courses(Long documentId) {
        Document d = readable(documentId);
        return programs.findUsingDocument(d.getDocNumber()).stream().map(p -> new Course(p.getId(), p.getCode(), p.getTitle(), p.getStatus().name())).toList();
    }

    /** A document a course may point to: the person who links it must be able to open it. */
    @Transactional(readOnly = true)
    public Document readable(Long documentId) {
        return documentAccess.requireReadable(documents.findById(documentId).orElseThrow(() -> AppException.notFound("Document", documentId)));
    }
}
