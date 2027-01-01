package com.qms.module.lms.plan;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.lms.dto.request.TrainingHistoryImportRequest;
import com.qms.module.lms.dto.response.TrainingHistoryImportResponse;
import com.qms.module.lms.service.TrainingHistoryImportService;
import com.qms.module.notification.due.DueSource;
import com.qms.module.qms.register.QualityFiles;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Training a person did at a vendor or authority, or before this system was used. */
@Service
@RequiredArgsConstructor
public class EarlierTrainingService implements DueSource {

    private final JdbcTemplate                 jdbc;
    private final TrainingPlanAccess           access;
    private final UserRepository               users;
    private final QualityFiles                 files;
    private final TrainingHistoryImportService history;

    public record Input(Long userId, Long programId, String title, String provider, LocalDate completedOn, LocalDate validUntil, Integer score, String note) {}

    public record Decision(Boolean accept, String note) {}

    /** Everything for a planner, the own people for a department head, and always the own entries. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        boolean all = access.plan();
        Long me = access.me().getId();
        Map<Long, List<Map<String, Object>>> proofs = new HashMap<>();
        jdbc.query("SELECT record_id, id, file_name FROM qms_register_file WHERE register_key = ? ORDER BY id", rs -> {
            proofs.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(Map.of("id", rs.getLong(2), "fileName", rs.getString(3)));
        }, QualityFiles.TRAINING);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT t.id AS "id", t.user_id AS "userId", TRIM(CONCAT(u.first_name, ' ', u.last_name)) AS "userName", u.department AS "department", u.department_id AS "departmentId",
                       p.code AS "programCode", t.title AS "title", t.provider AS "provider", t.completed_on AS "completedOn", t.valid_until AS "validUntil", t.score AS "score", t.note AS "note",
                       t.status AS "status", t.entered_by_name AS "enteredBy", t.entered_at AS "enteredAt", t.decided_by_name AS "decidedBy", t.decided_at AS "decidedAt", t.decision_note AS "decisionNote"
                  FROM lms_earlier_training t JOIN users u ON u.id = t.user_id LEFT JOIN lms_programs p ON p.id = t.program_id ORDER BY t.id DESC""").stream()
                .filter(t -> all || me.equals(t.get("userId")) || access.heads((Long) t.get("departmentId"))).toList();
        rows.forEach(t -> t.put("files", proofs.getOrDefault((Long) t.get("id"), List.of())));
        return rows;
    }

    /** A planner enters it for somebody else and it counts at once; for oneself it waits for a planner. */
    @Audited(action = AuditAction.CREATE, module = AuditModule.TRAINING, entityType = "EarlierTraining", description = "Earlier or outside training entered")
    @Transactional
    public Long add(Input in, MultipartFile file) {
        User me = access.me();
        Long userId = in.userId() == null ? me.getId() : in.userId();
        boolean own = userId.equals(me.getId());
        if (!own && !access.plan()) throw AppException.forbidden("Only a training planner enters training for somebody else.");
        User person = users.findByIdAndIsDeletedFalse(userId).filter(u -> !Boolean.TRUE.equals(u.getIsSystem())).orElseThrow(() -> AppException.badRequest("Choose an existing person."));
        String title = in.programId() == null ? text(in.title(), 255, "title")
                : jdbc.queryForList("SELECT title FROM lms_programs WHERE id = ? AND NOT is_deleted", String.class, in.programId()).stream().findFirst().orElseThrow(() -> AppException.badRequest("Choose an existing course."));
        if (title == null) throw AppException.badRequest("Choose a course or write down the name of the training.");
        LocalDate today = LocalDate.now(ZoneIds.app());
        if (in.completedOn() == null) throw AppException.badRequest("Say when the training was done.");
        if (in.completedOn().isAfter(today)) throw AppException.badRequest("The training cannot be done in the future.");
        if (in.validUntil() != null && in.validUntil().isBefore(in.completedOn())) throw AppException.badRequest("\"Valid until\" is before the day it was done.");
        if (in.score() != null && (in.score() < 0 || in.score() > 100)) throw AppException.badRequest("The score is between 0 and 100.");
        if (file == null || file.isEmpty()) throw AppException.badRequest("Add the certificate or another proof as a file.");

        Long id = jdbc.queryForObject("""
                INSERT INTO lms_earlier_training (user_id, program_id, title, provider, completed_on, valid_until, score, note, status, entered_by_name, entered_at)
                VALUES (?,?,?,?,?,?,?,?,'WAITING',?,?) RETURNING id""", Long.class, userId, in.programId(), title, text(in.provider(), 200, "provider"), in.completedOn(), in.validUntil(), in.score(),
                text(in.note(), 900, "note"), me.getFullName(), ZoneIds.nowApp());
        files.add(QualityFiles.TRAINING, id, file);
        if (!own) accept(id, null);
        AuditContextHolder.set(AuditContext.builder().entityType("EarlierTraining").entityId(id)
                .description("Earlier or outside training of " + person.getFullName() + " entered: " + title + ", done on " + in.completedOn()).build());
        return id;
    }

    @Audited(action = AuditAction.APPROVE, module = AuditModule.TRAINING, entityType = "EarlierTraining", entityIdArgIndex = 0, description = "Earlier or outside training decided")
    @Transactional
    public void decide(Long id, Decision d) {
        Map<String, Object> t = row(id);
        if (access.me().getId().equals(t.get("user_id"))) throw AppException.forbidden("Somebody else has to accept your training.");
        if (!"WAITING".equals(t.get("status"))) throw AppException.badRequest("This entry is already decided.");
        if (d.accept() == null) throw AppException.badRequest("Accept or refuse.");
        String note = text(d.note(), 500, "note");
        if (d.accept()) accept(id, note);
        else {
            if (note == null) throw AppException.badRequest("Say why it is refused.");
            close(id, "REFUSED", note, null);
        }
        AuditContextHolder.set(AuditContext.builder().description("Earlier or outside training " + (d.accept() ? "accepted: " : "refused: ") + t.get("title") + (note == null ? "" : ". " + note)).build());
    }

    @Transactional(readOnly = true)
    public QualityFiles.Download file(Long id, Long fileId) { return files.read(QualityFiles.TRAINING, id, fileId); }

    /** Whose training is it? Used in the access rule of the file. */
    @Transactional(readOnly = true)
    public Long personOf(Long id) { return (Long) row(id).get("user_id"); }

    /** A course of this system counts as done from then on. */
    private void accept(Long id, String note) {
        Map<String, Object> t = row(id);
        Long enrollment = null;
        if (t.get("program_id") != null) {
            TrainingHistoryImportRequest.HistoryRecord r = new TrainingHistoryImportRequest.HistoryRecord();
            r.setProgramCode(jdbc.queryForObject("SELECT code FROM lms_programs WHERE id = ?", String.class, t.get("program_id")));
            r.setCompletedOn(((java.sql.Date) t.get("completed_on")).toLocalDate());
            r.setScorePercent((Integer) t.get("score"));
            r.setNotes((String) t.get("note"));
            TrainingHistoryImportRequest req = new TrainingHistoryImportRequest();
            req.setBatchLabel("EARLIER-TRAINING-" + id);
            req.setRecords(List.of(r));
            TrainingHistoryImportResponse made = history.importForUser((Long) t.get("user_id"), req);
            if (made.getCreatedEnrollmentIds().isEmpty())
                throw AppException.badRequest("This person already has the course " + r.getProgramCode() + " in their list. If it is still open, excuse them from it instead.");
            enrollment = made.getCreatedEnrollmentIds().get(0);
        }
        close(id, "ACCEPTED", note, enrollment);
    }

    private void close(Long id, String status, String note, Long enrollment) {
        jdbc.update("UPDATE lms_earlier_training SET status = ?, decided_by_name = ?, decided_at = ?, decision_note = ?, enrollment_id = ? WHERE id = ?",
                status, access.me().getFullName(), ZoneIds.nowApp(), note, enrollment, id);
    }

    private Map<String, Object> row(Long id) {
        return jdbc.queryForList("SELECT * FROM lms_earlier_training WHERE id = ?", id).stream().findFirst().orElseThrow(() -> AppException.notFound("Training entry", id));
    }

    private static String text(String s, int max, String what) {
        if (s == null || s.isBlank()) return null;
        if (s.trim().length() > max) throw AppException.badRequest("The " + what + " can have " + max + " characters at most.");
        return s.trim();
    }

    /** 30 and 7 days before an outside certificate runs out, and on the last day. */
    @Override
    @Transactional(readOnly = true)
    public List<Due> due(LocalDate today) {
        List<Due> out = new ArrayList<>();
        for (Map<String, Object> t : jdbc.queryForList("SELECT user_id, title, valid_until FROM lms_earlier_training WHERE status = 'ACCEPTED' AND valid_until BETWEEN ? AND ?", today, today.plusDays(30))) {
            LocalDate until = ((java.sql.Date) t.get("valid_until")).toLocalDate();
            if (!List.of(0L, 7L, 30L).contains(ChronoUnit.DAYS.between(today, until))) continue;
            users.findByIdAndIsDeletedFalse((Long) t.get("user_id")).filter(u -> Boolean.TRUE.equals(u.getIsActive()))
                    .ifPresent(u -> out.add(new Due(List.of(u), "Your outside certificate runs out: " + t.get("title"), until)));
        }
        return out;
    }
}
