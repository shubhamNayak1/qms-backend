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
import com.qms.module.lms.notify.TrainingAssigned;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.lms.repository.TrainingProgramRepository;
import com.qms.module.lms.service.Retraining;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Collectors;
import java.util.Set;

/** The one place where training and documents meet: a new version of a document starts its courses again. */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentTrainingService {

    private static final String NEW_VERSION = "New version of a document: ";

    private final TrainingProgramRepository programs;
    private final EnrollmentRepository      enrollments;
    private final DocumentRepository        documents;
    private final DocumentAccessService     documentAccess;
    private final UserRepository            users;
    private final ApplicationEventPublisher events;

    /** @param asked people who learn this version in the course, {@code done} of them have finished it */
    public record Course(Long id, String code, String title, String status, int asked, int done) {}

    /** Points the course to the new version and gives everyone who finished it a new training. */
    @Audited(action = AuditAction.TRAINING_ASSIGNED, module = AuditModule.TRAINING, entityType = "TrainingProgram", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void newVersion(Long programId, Long documentId) {
        TrainingProgram p = programs.findById(programId).orElseThrow(() -> AppException.notFound("Training Program", programId));
        Document d = documents.findById(documentId).orElseThrow(() -> AppException.notFound("Document", documentId));
        String name = nameOf(d);
        LocalDate deadline = deadline(p, d);
        boolean again = p.getContents().stream().anyMatch(c -> d.getDocNumber().equals(c.getDmsDocNumber()));
        again |= p.getDocumentLinks().stream().anyMatch(l -> d.getDocNumber().equals(l.getDmsDocNumber()) && Boolean.TRUE.equals(l.getTriggerReviewOnUpdate()));
        pointTo(p, d);
        programs.save(p);
        int started = 0;
        if (again && p.getStatus() == ProgramStatus.ACTIVE) {
            for (Enrollment last : enrollments.findLatestCompleted(programId)) {
                if (users.findById(last.getUserId()).filter(u -> Boolean.TRUE.equals(u.getIsActive()) && !Boolean.TRUE.equals(u.getIsDeleted())).isEmpty()) continue;
                Enrollment e = enrollments.save(Enrollment.builder().userId(last.getUserId()).userName(last.getUserName()).userEmail(last.getUserEmail()).userDepartment(last.getUserDepartment())
                        .program(p).status(EnrollmentStatus.ALLOCATED).assignedByName("SYSTEM").assignmentReason(reasonFor(d))
                        .dueDate(deadline)
                        .progressPercent(0).attemptsUsed(0).build());
                events.publishEvent(new TrainingAssigned(e.getId()));
                started++;
            }
        }
        log.info("{}: course {} now uses it, {} trainings started again", name, p.getCode(), started);
        AuditContextHolder.set(AuditContext.builder().entityId(programId).description(p.getCode() + " now uses " + name
                + (started == 0 ? "" : started == 1 ? ". 1 person is trained again" : ". " + started + " people are trained again")).build());
    }

    /** Approved: the course starts now, so that people are trained by the effective date. Not when nobody would be trained again. */
    @Transactional(readOnly = true)
    public boolean startsEarly(Long programId, Long documentId) {
        TrainingProgram p = programs.findById(programId).orElseThrow();
        String number = documents.findById(documentId).orElseThrow().getDocNumber();
        return p.getStatus() == ProgramStatus.ACTIVE && !uses(p, documentId) && (p.getContents().stream().anyMatch(c -> number.equals(c.getDmsDocNumber()))
                || p.getDocumentLinks().stream().anyMatch(l -> number.equals(l.getDmsDocNumber()) && Boolean.TRUE.equals(l.getTriggerReviewOnUpdate())));
    }

    /** The course already teaches this version. */
    @Transactional(readOnly = true)
    public boolean uses(Long programId, Long documentId) { return uses(programs.findById(programId).orElseThrow(), documentId); }

    private static boolean uses(TrainingProgram p, Long documentId) {
        return p.getContents().stream().anyMatch(c -> documentId.equals(c.getDmsDocumentId())) || p.getDocumentLinks().stream().anyMatch(l -> documentId.equals(l.getDmsDocumentId()));
    }

    /** The effective date was set: training for a new version, also one still open from the version before, is due the day before. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void dueBefore(Long programId, Long documentId) {
        Document d = documents.findById(documentId).orElseThrow();
        LocalDate last = lastDay(d);
        if (last == null) return;
        learners(programs.findById(programId).orElseThrow(), d).stream().filter(e -> open(e) && isForVersionOf(e, d) && (e.getDueDate() == null || e.getDueDate().isAfter(last))).forEach(e -> { e.setDueDate(last); enrollments.save(e); });
    }

    /** Withdrawn before it was in use: the course goes back to the version in use, and the training nobody needs ends. */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.TRAINING, entityType = "TrainingProgram", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void backToVersionInUse(Long programId, Long documentId) {
        TrainingProgram p = programs.findById(programId).orElseThrow();
        Document gone = documents.findById(documentId).orElseThrow();
        documents.findAllVersionsByDocNumber(gone.getDocNumber()).stream().filter(Document::isEffective).findFirst().ifPresent(d -> { pointTo(p, d); programs.save(p); });
        List<Enrollment> ended = startedBy(programId, gone).stream().filter(DocumentTrainingService::open).toList();
        for (Enrollment e : ended) {
            e.setStatus(EnrollmentStatus.CANCELLED);
            e.setCancelReason(nameOf(gone) + " was withdrawn");
            e.setCancelledByName("SYSTEM");
            e.setCancelledAt(ZoneIds.nowApp());
            enrollments.save(e);
        }
        AuditContextHolder.set(AuditContext.builder().entityId(programId).description(nameOf(gone) + " was withdrawn. " + p.getCode() + " uses the version in use again, trainings ended: " + ended.size()).build());
    }

    private static boolean open(Enrollment e) { return Retraining.OPEN.contains(e.getStatus()); }

    private List<Enrollment> startedBy(Long programId, Document d) { return enrollments.findByProgram_IdAndAssignmentReasonAndIsDeletedFalse(programId, reasonFor(d)); }

    /** Everyone this version was given to, and whoever is still at the course while it teaches this version. */
    private Collection<Enrollment> learners(TrainingProgram p, Document d) {
        Set<Enrollment> all = new LinkedHashSet<>(startedBy(p.getId(), d));
        Set<Long> users = all.stream().filter(e -> !e.getStatus().isReplaced()).map(Enrollment::getUserId).collect(Collectors.toSet());
        if (uses(p, d.getId())) enrollments.findByProgram_IdAndStatusInAndIsDeletedFalse(p.getId(), Retraining.OPEN).stream().filter(e -> users.add(e.getUserId())).forEach(all::add);
        return all;
    }

    private static boolean isForVersionOf(Enrollment e, Document d) {
        return e.getAssignmentReason() != null && e.getAssignmentReason().startsWith(NEW_VERSION + d.getDocNumber() + " v");
    }

    private static String nameOf(Document d) { return d.getDocNumber() + " v" + d.getVersion(); }

    private static String reasonFor(Document d) { return NEW_VERSION + nameOf(d); }

    /** The day before a version becomes effective; null when it is in use or has no date yet. */
    private static LocalDate lastDay(Document d) {
        LocalDate from = d.getEffectiveDate();
        return d.isEffective() || from == null || !from.isAfter(LocalDate.now(ZoneIds.app())) ? null : from.minusDays(1);
    }

    private static LocalDate deadline(TrainingProgram p, Document d) {
        LocalDate own = p.getCompletionDeadlineDays() == null ? null : LocalDate.now(ZoneIds.app()).plusDays(p.getCompletionDeadlineDays()), last = lastDay(d);
        return own == null || last != null && last.isBefore(own) ? last : own;
    }

    private static void pointTo(TrainingProgram p, Document d) {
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
        }
    }

    @Transactional(readOnly = true)
    public List<Long> coursesWith(Long documentId) {
        return documents.findById(documentId).map(d -> programs.findUsingDocument(d.getDocNumber()).stream().map(TrainingProgram::getId).toList()).orElse(List.of());
    }

    @Transactional(readOnly = true)
    public List<Course> courses(Long documentId) {
        Document d = readable(documentId);
        return programs.findUsingDocument(d.getDocNumber()).stream().map(p -> {
            List<Enrollment> given = learners(p, d).stream().filter(e -> !e.getStatus().isReplaced()).toList();
            return new Course(p.getId(), p.getCode(), p.getTitle(), p.getStatus().name(), given.size(),
                    (int) given.stream().filter(e -> e.getStatus() == EnrollmentStatus.COMPLETED || e.getStatus() == EnrollmentStatus.WAIVED).count());
        }).toList();
    }

    /** A document a course may point to: the person who links it must be able to open it. */
    @Transactional(readOnly = true)
    public Document readable(Long documentId) {
        return documentAccess.requireReadable(documents.findById(documentId).orElseThrow(() -> AppException.notFound("Document", documentId)));
    }
}
