package com.qms.module.lms.service;

import com.qms.common.exception.AppException;
import com.qms.module.lms.dto.request.AttendanceRequest;
import com.qms.module.lms.dto.request.TrainingSessionRequest;
import com.qms.module.lms.dto.response.TrainingSessionResponse;
import com.qms.module.lms.entity.Classroom;
import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.entity.TrainingAttendance;
import com.qms.module.lms.entity.TrainingProgram;
import com.qms.module.lms.entity.TrainingSession;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.enums.ProgramStatus;
import com.qms.module.lms.enums.SessionStatus;
import com.qms.module.lms.repository.ClassroomRepository;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.lms.repository.TrainingAttendanceRepository;
import com.qms.module.lms.repository.TrainingProgramRepository;
import com.qms.module.lms.repository.TrainingSessionRepository;
import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.annotation.Audited;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TrainingSessionService {

    private final TrainingSessionRepository    sessionRepository;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final TrainingProgramRepository    programRepository;
    private final TrainingAttendanceRepository attendanceRepository;
    private final EnrollmentRepository         enrollmentRepository;
    private final ClassroomRepository          classroomRepository;
    private final EnrollmentService            enrollmentService;

    // ── Queries ──────────────────────────────────────────────

    public List<TrainingSessionResponse> getByProgram(Long programId) {
        return sessionRepository.findByProgram_IdOrderBySessionDateAsc(programId)
                .stream().map(this::toResponse).toList();
    }

    public TrainingSessionResponse getById(Long sessionId) {
        return toResponseWithAttendance(findSessionById(sessionId));
    }

    // ── Create ───────────────────────────────────────────────

    @Audited(action = AuditAction.CREATE, module = AuditModule.TRAINING, entityType = "TrainingSession",
             entityIdArgIndex = 0, description = "Training session created")
    @Transactional
    public TrainingSessionResponse create(Long programId, TrainingSessionRequest req) {
        TrainingProgram program = programRepository.findByIdAndIsDeletedFalse(programId)
                .orElseThrow(() -> AppException.notFound("Training Program", programId));

        if (program.getStatus() != ProgramStatus.APPROVED
                && program.getStatus() != ProgramStatus.PLANNED
                && program.getStatus() != ProgramStatus.ACTIVE) {
            throw AppException.badRequest(
                    "Sessions can only be added to APPROVED, PLANNED, or ACTIVE programs. Current: "
                    + program.getStatus());
        }

        Classroom classroom = resolveClassroom(req.getClassroomId());
        Integer resolvedMax = req.getMaxParticipants();
        if (classroom != null) {
            // TM-21 — enforce classroom capacity at session create time too:
            // a requested maxParticipants cannot exceed the room's seat count.
            if (resolvedMax != null && resolvedMax > classroom.getCapacity()) {
                throw AppException.badRequest(
                        "maxParticipants " + resolvedMax
                        + " exceeds classroom capacity " + classroom.getCapacity()
                        + " (" + classroom.getCode() + ")");
            }
            if (resolvedMax == null) resolvedMax = classroom.getCapacity();
        }

        requireTimes(req.getSessionDate(), req.getSessionEndDate(), req.getStartTime(), req.getEndTime());
        TrainingSession session = TrainingSession.builder()
                .program(program)
                .sessionDate(req.getSessionDate())
                .sessionEndDate(req.getSessionEndDate())
                .startTime(req.getStartTime())
                .endTime(req.getEndTime())
                .venue(req.getVenue())
                .classroom(classroom)
                .meetingLink(req.getMeetingLink())
                .trainerId(req.getTrainerId() != null ? req.getTrainerId()   : program.getTrainerId())
                .trainerName(req.getTrainerName() != null ? req.getTrainerName() : program.getTrainerName())
                .coordinatorId(req.getCoordinatorId() != null ? req.getCoordinatorId() : program.getCoordinatorId())
                .coordinatorName(req.getCoordinatorName() != null ? req.getCoordinatorName() : program.getCoordinatorName())
                .maxParticipants(resolvedMax)
                .notes(req.getNotes())
                .status(SessionStatus.SCHEDULED)
                .createdBy(currentUsername())
                .build();

        requireRoomFree(session);
        useQualifiedTrainer(session, req.getQualifiedTrainerId());
        TrainingSession saved = sessionRepository.save(session);
        log.info("Session created for program {} on {}", programId, req.getSessionDate());
        return toResponse(saved);
    }

    // ── Update ───────────────────────────────────────────────

    @Audited(action = AuditAction.UPDATE, module = AuditModule.TRAINING, entityType = "TrainingSession",
             entityIdArgIndex = 0, description = "Training session updated")
    @Transactional
    public TrainingSessionResponse update(Long sessionId, TrainingSessionRequest req) {
        TrainingSession session = findSessionById(sessionId);
        if (session.getStatus() == SessionStatus.COMPLETED
                || session.getStatus() == SessionStatus.CANCELLED) {
            throw AppException.badRequest("Cannot update a " + session.getStatus() + " session");
        }
        if (req.getSessionDate()      != null) session.setSessionDate(req.getSessionDate());
        if (req.getSessionEndDate()   != null) session.setSessionEndDate(req.getSessionEndDate());
        if (req.getStartTime()        != null) session.setStartTime(req.getStartTime());
        if (req.getEndTime()          != null) session.setEndTime(req.getEndTime());
        requireTimes(session.getSessionDate(), session.getSessionEndDate(), session.getStartTime(), session.getEndTime());
        if (req.getVenue()            != null) session.setVenue(req.getVenue());
        if (req.getMeetingLink()      != null) session.setMeetingLink(req.getMeetingLink());
        if (req.getTrainerId()        != null) session.setTrainerId(req.getTrainerId());
        if (req.getTrainerName()      != null) session.setTrainerName(req.getTrainerName());
        if (req.getCoordinatorId()    != null) session.setCoordinatorId(req.getCoordinatorId());
        if (req.getCoordinatorName()  != null) session.setCoordinatorName(req.getCoordinatorName());
        if (req.getClassroomId() != null) {
            // classroomId == 0 is interpreted as "clear"
            session.setClassroom(req.getClassroomId() == 0L ? null : resolveClassroom(req.getClassroomId()));
        }
        if (req.getMaxParticipants() != null) {
            Classroom c = session.getClassroom();
            if (c != null && req.getMaxParticipants() > c.getCapacity()) {
                throw AppException.badRequest(
                        "maxParticipants " + req.getMaxParticipants()
                        + " exceeds classroom capacity " + c.getCapacity()
                        + " (" + c.getCode() + ")");
            }
            session.setMaxParticipants(req.getMaxParticipants());
        }
        if (req.getNotes() != null) session.setNotes(req.getNotes());
        requireRoomFree(session);
        useQualifiedTrainer(session, req.getQualifiedTrainerId() != null ? req.getQualifiedTrainerId() : session.getQualifiedTrainerId());
        return toResponse(sessionRepository.save(session));
    }

    /** One room, one session at a time. */
    private void requireRoomFree(TrainingSession s) {
        if (s.getClassroom() == null) return;
        LocalDate to = s.getSessionEndDate() == null ? s.getSessionDate() : s.getSessionEndDate();
        sessionRepository.findInWindow(s.getSessionDate(), to).stream()
                .filter(o -> !o.getId().equals(s.getId()) && o.getClassroom() != null && o.getClassroom().getId().equals(s.getClassroom().getId()))
                .filter(o -> s.getStartTime() == null || s.getEndTime() == null || o.getStartTime() == null || o.getEndTime() == null
                        || s.getStartTime().isBefore(o.getEndTime()) && o.getStartTime().isBefore(s.getEndTime()))
                .findFirst().ifPresent(o -> { throw AppException.conflict(s.getClassroom().getName() + " is already booked at that time for " + o.getProgram().getTitle() + "."); });
    }

    /** Once somebody is qualified for a training, only a person from that list may give it. */
    private void useQualifiedTrainer(TrainingSession s, Long id) {
        var able = jdbc.queryForList("SELECT t.id, t.user_id, t.name FROM lms_trainer t JOIN lms_trainer_program p ON p.trainer_id = t.id WHERE p.program_id = ? AND t.active", s.getProgram().getId());
        if (able.isEmpty()) return;
        var t = able.stream().filter(x -> x.get("id").equals(id)).findFirst()
                .orElseThrow(() -> AppException.badRequest("Choose a trainer who is qualified for this training."));
        s.setQualifiedTrainerId(id);
        s.setTrainerId((Long) t.get("user_id"));
        s.setTrainerName((String) t.get("name"));
    }

    /** No classroom training while the induction is still open. */
    private void requireInductionDone(TrainingSession session, Enrollment e) {
        if (session.getProgram().getTrainingType() == com.qms.module.lms.enums.TrainingType.INDUCTION) return;
        boolean open = enrollmentRepository.findByUserIdAndIsDeletedFalse(e.getUserId()).stream()
                .anyMatch(x -> x.getProgram().getTrainingType() == com.qms.module.lms.enums.TrainingType.INDUCTION && (Retraining.OPEN.contains(x.getStatus()) || x.getStatus() == EnrollmentStatus.FAILED));
        if (open) throw AppException.badRequest(e.getUserName() + " has to finish the induction before a classroom training.");
    }

    private static void requireTimes(LocalDate from, LocalDate to, LocalTime start, LocalTime end) {
        if (from != null && to != null && to.isBefore(from))
            throw AppException.badRequest("The end date is before the session date.");
        boolean oneDay = to == null || to.equals(from);
        if (oneDay && start != null && end != null && !end.isAfter(start))
            throw AppException.badRequest("The end time must be after the start time.");
    }

    private Classroom resolveClassroom(Long classroomId) {
        if (classroomId == null || classroomId == 0L) return null;
        Classroom c = classroomRepository.findById(classroomId)
                .orElseThrow(() -> AppException.notFound("Classroom", classroomId));
        if (!Boolean.TRUE.equals(c.getIsActive())) {
            throw AppException.badRequest("Classroom " + c.getCode() + " is retired");
        }
        return c;
    }

    // ── Status transitions ───────────────────────────────────

    @Audited(action = AuditAction.CANCEL, module = AuditModule.TRAINING, entityType = "TrainingSession",
             entityIdArgIndex = 0, description = "Training session cancelled")
    @Transactional
    public TrainingSessionResponse cancel(Long sessionId, String reason) {
        TrainingSession session = findSessionById(sessionId);
        if (session.getStatus() == SessionStatus.COMPLETED) {
            throw AppException.badRequest("Cannot cancel a COMPLETED session");
        }
        session.setStatus(SessionStatus.CANCELLED);
        session.setCancellationReason(reason);
        log.info("Session {} cancelled", sessionId);
        return toResponse(sessionRepository.save(session));
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.TRAINING, entityType = "TrainingSession",
             entityIdArgIndex = 0, description = "Training session marked COMPLETED")
    @Transactional
    public TrainingSessionResponse complete(Long sessionId) {
        TrainingSession session = findSessionById(sessionId);
        if (session.getStatus() == SessionStatus.CANCELLED) {
            throw AppException.badRequest("Cannot complete a CANCELLED session");
        }
        session.setStatus(SessionStatus.COMPLETED);
        log.info("Session {} marked as COMPLETED", sessionId);
        return toResponseWithAttendance(sessionRepository.save(session));
    }

    // ── Attendance ───────────────────────────────────────────

    @Audited(action = AuditAction.UPDATE, module = AuditModule.TRAINING, entityType = "TrainingSession",
             entityIdArgIndex = 0, description = "Attendance marked for training session")
    @Transactional
    public TrainingSessionResponse markAttendance(Long sessionId, AttendanceRequest req) {
        TrainingSession session = findSessionById(sessionId);

        if (session.getStatus() == SessionStatus.CANCELLED) {
            throw AppException.badRequest("Cannot mark attendance for a CANCELLED session");
        }
        if (!session.isWithinAttendanceWindow()) {
            throw AppException.badRequest(
                    "Attendance can only be marked within ±2 days of the session date ("
                    + session.getSessionDate() + ")");
        }

        String markedBy = currentUsername();
        LocalDate today  = LocalDate.now();

        // Phase 4 Stage 8D (TM-21 / TM-23 / TM-24) — classroom/maxParticipants cap.
        // Count existing present attendees that aren't being updated in this
        // batch, then add the present attendees from the request and refuse
        // if the total exceeds the hard cap. The cap is the tightest of
        // (classroom.capacity, maxParticipants).
        Integer hardCap = resolveHardCap(session);
        if (hardCap != null) {
            java.util.Set<Long> inBatch = new java.util.HashSet<>();
            for (AttendanceRequest.AttendeeRecord a : req.getAttendees()) {
                inBatch.add(a.getEnrollmentId());
            }
            long existingPresent = attendanceRepository
                    .findBySession_Id(sessionId).stream()
                    .filter(att -> Boolean.TRUE.equals(att.getIsPresent()))
                    .filter(att -> !inBatch.contains(att.getEnrollmentId()))
                    .count();
            long newPresent = req.getAttendees().stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsPresent()))
                    .count();
            long total = existingPresent + newPresent;
            if (total > hardCap) {
                throw AppException.badRequest(
                        "Attendance " + total + " exceeds session capacity " + hardCap
                        + (session.getClassroom() != null
                                ? " (classroom " + session.getClassroom().getCode() + ")"
                                : ""));
            }
        }

        for (AttendanceRequest.AttendeeRecord a : req.getAttendees()) {
            var assigned = enrollmentRepository.findByIdAndIsDeletedFalse(a.getEnrollmentId())
                    .filter(e -> e.getProgram().getId().equals(session.getProgram().getId()) && e.getUserId().equals(a.getUserId()))
                    .orElseThrow(() -> AppException.badRequest("One of these people is not assigned to this training."));
            if (Boolean.TRUE.equals(a.getIsPresent())) requireInductionDone(session, assigned);
            TrainingAttendance attendance = attendanceRepository
                    .findBySession_IdAndEnrollmentId(sessionId, a.getEnrollmentId())
                    .orElseGet(() -> TrainingAttendance.builder()
                            .session(session)
                            .enrollmentId(a.getEnrollmentId())
                            .userId(a.getUserId())
                            .build());

            attendance.setUserName(a.getUserName());
            attendance.setIsPresent(a.getIsPresent());
            attendance.setAttendanceDate(a.getAttendanceDate() != null ? a.getAttendanceDate() : today);
            attendance.setNotes(a.getNotes());
            attendance.setMarkedBy(markedBy);
            attendance.setMarkedAt(LocalDateTime.now());
            attendanceRepository.save(attendance);

            follow(assigned, attendance);
        }

        if (session.getStatus() == SessionStatus.SCHEDULED) {
            session.setStatus(SessionStatus.IN_PROGRESS);
            sessionRepository.save(session);
        }

        log.info("Attendance marked for session {} by {}", sessionId, markedBy);
        return toResponseWithAttendance(session);
    }

    /** Being present starts the training; correcting it to absent takes that back while nothing else was done. */
    private void follow(Enrollment e, TrainingAttendance attendance) {
        boolean waiting = e.getStatus() == EnrollmentStatus.ALLOCATED || e.getStatus() == EnrollmentStatus.ENROLLED;
        if (Boolean.TRUE.equals(attendance.getIsPresent())) {
            if (!waiting && e.getStatus() != EnrollmentStatus.IN_PROGRESS) return;
            if (waiting) {
                e.setStatus(EnrollmentStatus.IN_PROGRESS);
                e.setStartedAt(LocalDateTime.now());
            }
            e.setAttendanceMarked(true);
            e.setAttendanceDate(attendance.getAttendanceDate());
            enrollmentRepository.save(e);
            enrollmentService.completeIfNothingFollows(e);   // all read before the class
        } else if (e.getStatus() == EnrollmentStatus.IN_PROGRESS && Boolean.TRUE.equals(e.getAttendanceMarked())
                && (e.getAttemptsUsed() == null || e.getAttemptsUsed() == 0)
                && !attendanceRepository.existsByEnrollmentIdAndIsPresentTrue(e.getId())) {
            e.setStatus(EnrollmentStatus.ALLOCATED);
            e.setStartedAt(null);
            e.setAttendanceMarked(false);
            e.setAttendanceDate(null);
            enrollmentRepository.save(e);
        }
    }

    // ── Helpers ──────────────────────────────────────────────

    private TrainingSession findSessionById(Long id) {
        return sessionRepository.findById(id)
                .orElseThrow(() -> AppException.notFound("Training Session", id));
    }

    private String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "SYSTEM";
    }

    /** Tightest capacity between the booked classroom and the session's
     *  own maxParticipants. Null = unbounded. */
    private Integer resolveHardCap(TrainingSession s) {
        Integer fromClassroom = s.getClassroom() != null ? s.getClassroom().getCapacity() : null;
        Integer fromMax       = s.getMaxParticipants();
        if (fromClassroom == null) return fromMax;
        if (fromMax == null)       return fromClassroom;
        return Math.min(fromClassroom, fromMax);
    }

    private TrainingSessionResponse toResponse(TrainingSession s) {
        long presentCount = s.getId() != null ? attendanceRepository.countPresentBySession(s.getId()) : 0;
        long totalEnrolled = s.getProgram() != null && s.getProgram().getId() != null
                ? enrollmentRepository.countByProgram_IdAndStatusAndIsDeletedFalse(
                        s.getProgram().getId(), EnrollmentStatus.ALLOCATED)
                  + enrollmentRepository.countByProgram_IdAndStatusAndIsDeletedFalse(
                        s.getProgram().getId(), EnrollmentStatus.IN_PROGRESS)
                  + enrollmentRepository.countByProgram_IdAndStatusAndIsDeletedFalse(
                        s.getProgram().getId(), EnrollmentStatus.ENROLLED)
                : 0;

        return TrainingSessionResponse.builder()
                .id(s.getId())
                .programId(s.getProgram() != null ? s.getProgram().getId() : null)
                .programCode(s.getProgram() != null ? s.getProgram().getCode() : null)
                .programTitle(s.getProgram() != null ? s.getProgram().getTitle() : null)
                .sessionDate(s.getSessionDate())
                .sessionEndDate(s.getSessionEndDate())
                .startTime(s.getStartTime())
                .endTime(s.getEndTime())
                .venue(s.getVenue())
                .classroomId(s.getClassroom() != null ? s.getClassroom().getId() : null)
                .classroomCode(s.getClassroom() != null ? s.getClassroom().getCode() : null)
                .classroomName(s.getClassroom() != null ? s.getClassroom().getName() : null)
                .classroomCapacity(s.getClassroom() != null ? s.getClassroom().getCapacity() : null)
                .meetingLink(s.getMeetingLink())
                .trainerId(s.getTrainerId())
                .trainerName(s.getTrainerName())
                .qualifiedTrainerId(s.getQualifiedTrainerId())
                .coordinatorId(s.getCoordinatorId())
                .coordinatorName(s.getCoordinatorName())
                .maxParticipants(s.getMaxParticipants())
                .status(s.getStatus())
                .cancellationReason(s.getCancellationReason())
                .notes(s.getNotes())
                .withinAttendanceWindow(s.isWithinAttendanceWindow())
                .presentCount(presentCount)
                .totalEnrolled(totalEnrolled)
                .createdAt(s.getCreatedAt())
                .createdBy(s.getCreatedBy())
                .build();
    }

    private TrainingSessionResponse toResponseWithAttendance(TrainingSession s) {
        List<TrainingSessionResponse.AttendanceSummary> attendanceSummaries =
                attendanceRepository.findBySession_Id(s.getId()).stream()
                        .map(a -> TrainingSessionResponse.AttendanceSummary.builder()
                                .id(a.getId())
                                .userId(a.getUserId())
                                .userName(a.getUserName())
                                .enrollmentId(a.getEnrollmentId())
                                .isPresent(a.getIsPresent())
                                .attendanceDate(a.getAttendanceDate())
                                .markedBy(a.getMarkedBy())
                                .notes(a.getNotes())
                                .build())
                        .toList();

        TrainingSessionResponse resp = toResponse(s);
        resp.setAttendance(attendanceSummaries);
        return resp;
    }
}
