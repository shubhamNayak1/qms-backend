package com.qms.module.lms.plan;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.util.FactsPdf;
import com.qms.common.util.ZoneIds;
import com.qms.module.admin.pdftemplate.service.PdfTemplateService;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.lms.dto.request.EnrollmentRequest;
import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.lms.service.EnrollmentService;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/** Yearly training needs, qualified trainers, one-to-one sessions and the training record of a person. */
@Service
@RequiredArgsConstructor
public class TrainingPlanService {

    private final JdbcTemplate         jdbc;
    private final TrainingPlanAccess   access;
    private final EnrollmentService    enrollments;
    private final EnrollmentRepository enrollmentRows;
    private final UserRepository       users;
    private final PdfTemplateService   design;

    // ── Yearly needs ──

    public record NeedInput(Integer year, List<Long> userIds, Long programId, String topic, String reason, Integer month) {}

    public record Decision(Boolean approve, String note) {}

    /** The people somebody may plan for: everyone for a planner, the own department for its head. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> people() {
        boolean all = access.plan();
        return jdbc.queryForList("""
                SELECT id AS "id", TRIM(CONCAT(first_name, ' ', last_name)) AS "name", username AS "username", department AS "department", department_id AS "departmentId", designation_id AS "jobRoleId"
                  FROM users WHERE NOT is_deleted AND is_active AND NOT COALESCE(is_system, FALSE) ORDER BY 2""").stream()
                .filter(u -> all || access.heads((Long) u.get("departmentId"))).toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> needs(int year) {
        boolean all = access.plan();
        Long me = access.me().getId();
        return jdbc.queryForList("""
                SELECT n.id AS "id", n.user_id AS "userId", TRIM(CONCAT(u.first_name, ' ', u.last_name)) AS "userName", u.department AS "department", u.department_id AS "departmentId",
                       n.program_id AS "programId", p.code AS "programCode", n.topic AS "topic", n.reason AS "reason", n.month AS "month", n.status AS "status",
                       n.proposed_by AS "proposedBy", n.proposed_at AS "proposedAt", n.decided_by AS "decidedBy", n.decided_at AS "decidedAt", n.decision_note AS "decisionNote",
                       CASE WHEN n.status <> 'APPROVED' OR p.id IS NULL THEN NULL ELSE %s END AS "state"
                  FROM lms_yearly_need n JOIN users u ON u.id = n.user_id LEFT JOIN lms_programs p ON p.id = n.program_id %s
                 WHERE n.year = ? ORDER BY n.month, 3""".formatted(JobRoleService.STATE, JobRoleService.LATEST), JobRoleService.today(), year).stream()
                .filter(n -> all || me.equals(n.get("userId")) || access.heads((Long) n.get("departmentId"))).toList();
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.TRAINING, entityType = "TrainingNeed", description = "Yearly training need added")
    @Transactional
    public int propose(NeedInput in) {
        if (in.year() == null || in.year() < 2000 || in.year() > 2100 || in.month() == null || in.month() < 1 || in.month() > 12) throw AppException.badRequest("Choose the year and the month.");
        if (YearMonth.of(in.year(), in.month()).isBefore(YearMonth.from(JobRoleService.today()))) throw AppException.badRequest("This month is already over.");
        if (in.userIds() == null || in.userIds().isEmpty()) throw AppException.badRequest("Choose at least one person.");
        String topic = in.programId() == null ? (in.topic() == null ? "" : in.topic().trim())
                : jdbc.queryForObject("SELECT title FROM lms_programs WHERE id = ?", String.class, in.programId());
        if (topic.isEmpty()) throw AppException.badRequest("Choose a training or write down the topic.");
        User me = access.me();
        for (Long id : in.userIds()) {
            User u = person(id);
            if (!access.plan() && !access.heads(u.getDepartmentId())) throw AppException.forbidden("You plan the training of your own department.");
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT COUNT(*) > 0 FROM lms_yearly_need WHERE year = ? AND user_id = ? AND LOWER(topic) = LOWER(?) AND status <> 'DECLINED'", Boolean.class, in.year(), id, topic)))
                throw AppException.conflict(u.getFullName() + " already has this need in " + in.year() + ".");
            jdbc.update("INSERT INTO lms_yearly_need (year, user_id, program_id, topic, reason, month, proposed_by_id, proposed_by, proposed_at) VALUES (?,?,?,?,?,?,?,?,?)",
                    in.year(), id, in.programId(), topic, in.reason(), in.month(), me.getId(), me.getFullName(), ZoneIds.nowApp());
        }
        return in.userIds().size();
    }

    /** Approving assigns the training, due at the end of the planned month. */
    @Audited(action = AuditAction.APPROVE, module = AuditModule.TRAINING, entityType = "TrainingNeed", entityIdArgIndex = 0, description = "Yearly training need decided")
    @Transactional
    public void decide(Long id, Decision d) {
        Map<String, Object> n = jdbc.queryForList("SELECT * FROM lms_yearly_need WHERE id = ? FOR UPDATE", id).stream().findFirst().orElseThrow(() -> AppException.notFound("Training need", id));
        if (!"PROPOSED".equals(n.get("status"))) throw AppException.badRequest("This need is already decided.");
        boolean yes = Boolean.TRUE.equals(d.approve());
        if (!yes && (d.note() == null || d.note().isBlank())) throw AppException.badRequest("Give the reason.");
        User me = access.me();
        if (me.getId().equals(n.get("user_id"))) throw AppException.forbidden("Somebody else decides about your own training.");
        jdbc.update("UPDATE lms_yearly_need SET status = ?, decided_by = ?, decided_at = ?, decision_note = ? WHERE id = ?", yes ? "APPROVED" : "DECLINED", me.getFullName(), ZoneIds.nowApp(), d.note(), id);
        if (!yes || n.get("program_id") == null) return;
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT COUNT(*) > 0 FROM lms_programs WHERE id = ? AND status IN ('ACTIVE', 'PLANNED')", Boolean.class, n.get("program_id"))))
            throw AppException.badRequest("This training is not running. Activate the programme first.");
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT COUNT(*) > 0 FROM lms_enrollments WHERE user_id = ? AND program_id = ? AND NOT is_deleted AND status NOT IN ('CANCELLED', 'EXPIRED', 'RETRAINING')", Boolean.class, n.get("user_id"), n.get("program_id")))) return;
        EnrollmentRequest q = new EnrollmentRequest();
        q.setProgramId((Long) n.get("program_id"));
        q.setUserId((Long) n.get("user_id"));
        q.setDueDate(YearMonth.of((Integer) n.get("year"), (Integer) n.get("month")).atEndOfMonth());
        q.setAssignmentReason("Yearly training need " + n.get("year"));
        enrollments.enroll(q);
    }

    // ── Qualified trainers ──

    public record TrainerInput(Long userId, String name, String organisation, String qualification, Boolean active, List<Long> programIds) {}

    @Transactional(readOnly = true)
    public List<Map<String, Object>> trainers(Long programId) {
        List<Map<String, Object>> out = jdbc.queryForList("""
                SELECT t.id AS "id", t.user_id AS "userId", t.name AS "name", t.organisation AS "organisation", t.qualification AS "qualification", t.active AS "active",
                       t.changed_by AS "changedBy", t.changed_at AS "changedAt" FROM lms_trainer t
                 WHERE CAST(? AS bigint) IS NULL OR t.active AND EXISTS (SELECT 1 FROM lms_trainer_program x WHERE x.trainer_id = t.id AND x.program_id = ?) ORDER BY t.active DESC, t.name""", programId, programId);
        for (var t : out) t.put("programs", jdbc.queryForList("SELECT p.id AS \"id\", p.code AS \"code\", p.title AS \"title\" FROM lms_trainer_program x JOIN lms_programs p ON p.id = x.program_id WHERE x.trainer_id = ? ORDER BY p.code", t.get("id")));
        return out;
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.TRAINING, entityType = "Trainer", description = "Qualified trainer saved")
    @Transactional
    public void saveTrainer(Long id, TrainerInput in) {
        String name = in.userId() != null ? person(in.userId()).getFullName() : in.name() == null ? "" : in.name().trim();
        if (name.isEmpty()) throw AppException.badRequest("Choose a person or write the name of the trainer.");
        if (in.qualification() == null || in.qualification().isBlank()) throw AppException.badRequest("Write down why this person is qualified.");
        if (in.programIds() == null || in.programIds().isEmpty()) throw AppException.badRequest("Choose the trainings this person may give.");
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT COUNT(*) > 0 FROM lms_trainer WHERE LOWER(name) = LOWER(?) AND id <> COALESCE(CAST(? AS bigint), -1)", Boolean.class, name, id)))
            throw AppException.conflict(name + " is already in the list.");
        String me = access.me().getFullName();
        if (id == null) id = jdbc.queryForObject("INSERT INTO lms_trainer (user_id, name, organisation, qualification, changed_by, changed_at) VALUES (?,?,?,?,?,?) RETURNING id", Long.class,
                in.userId(), name, in.organisation(), in.qualification().trim(), me, ZoneIds.nowApp());
        else jdbc.update("UPDATE lms_trainer SET user_id = ?, name = ?, organisation = ?, qualification = ?, active = ?, changed_by = ?, changed_at = ? WHERE id = ?",
                in.userId(), name, in.organisation(), in.qualification().trim(), !Boolean.FALSE.equals(in.active()), me, ZoneIds.nowApp(), id);
        jdbc.update("DELETE FROM lms_trainer_program WHERE trainer_id = ?", id);
        for (Long p : new LinkedHashSet<>(in.programIds())) jdbc.update("INSERT INTO lms_trainer_program (trainer_id, program_id) VALUES (?, ?)", id, p);
        com.qms.module.audit.context.AuditContextHolder.set(com.qms.module.audit.context.AuditContext.builder().entityType("Trainer").entityId(id)
                .description("Qualified trainer saved: " + name + (Boolean.FALSE.equals(in.active()) ? " (switched off)" : "") + ", trainings " + in.programIds()).build());
    }

    // ── One-to-one after a failed exam ──

    @Audited(action = AuditAction.UPDATE, module = AuditModule.TRAINING, entityType = "Enrollment", entityIdArgIndex = 0, description = "One-to-one session recorded")
    @Transactional
    public void coached(Long enrollmentId, String note) {
        Enrollment e = enrollmentRows.findByIdAndIsDeletedFalse(enrollmentId).orElseThrow(() -> AppException.notFound("Enrollment", enrollmentId));
        User me = access.me();
        if (me.getId().equals(e.getUserId())) throw AppException.forbidden("The trainer or department head writes this down.");
        if (!access.plan() && !access.heads(person(e.getUserId()).getDepartmentId())) throw AppException.forbidden("The trainer or department head writes this down.");
        if (!Boolean.TRUE.equals(e.getCoachingNeeded()) || e.getCoachedAt() != null) throw AppException.badRequest("No one-to-one session is needed here.");
        if (note == null || note.isBlank()) throw AppException.badRequest("Write down what was talked through.");
        e.setCoachedAt(ZoneIds.nowApp());
        e.setCoachedBy(me.getFullName());
        e.setCoachingNote(note.trim());
    }

    // ── Training record of a person ──

    /** Everything a person was trained in since joining. */
    @Transactional(readOnly = true)
    public byte[] recordPdf(Long userId) {
        User u = users.findById(userId).orElseThrow(() -> AppException.notFound("User", userId));
        com.qms.module.audit.download.HandedOutFiles.about(com.qms.common.enums.AuditModule.TRAINING, "User", userId, u.getFullName());
        Map<String, Object> role = jdbc.queryForList("SELECT d.title, d.job_description, d.responsibilities FROM users u JOIN qms_designation d ON d.id = u.designation_id WHERE u.id = ?", userId).stream().findFirst().orElse(Map.of());
        List<String[]> facts = new ArrayList<>();
        fact(facts, "Name", u.getFullName());
        fact(facts, "Employee number", u.getEmployeeId());
        fact(facts, "Department", u.getDepartment());
        fact(facts, "Job role", role.getOrDefault("title", u.getDesignation()));
        fact(facts, "Joined on", u.getJoiningDate());
        fact(facts, "Job description", role.get("job_description"));
        fact(facts, "Responsibilities", role.get("responsibilities"));
        Map<String, List<Map<String, Object>>> parts = new LinkedHashMap<>();
        parts.put("Training", jdbc.queryForList("""
                SELECT p.code AS "Code", p.title AS "Training", INITCAP(REPLACE(e.status, '_', ' ')) AS "Status", CAST(e.completed_at AS date) AS "Completed", e.last_score || ' %' AS "Score",
                       COALESCE((SELECT MAX(s.trainer_name) FROM lms_training_attendance a JOIN lms_training_sessions s ON s.id = a.session_id WHERE a.enrollment_id = e.id AND a.is_present), p.trainer_name) AS "Trainer",
                       (SELECT MAX(c.certificate_number) FROM lms_certificates c WHERE c.enrollment_id = e.id) AS "Certificate"
                  FROM lms_enrollments e JOIN lms_programs p ON p.id = e.program_id WHERE e.user_id = ? AND NOT e.is_deleted AND e.status <> 'CANCELLED' ORDER BY COALESCE(e.completed_at, e.created_at), e.id""", userId));
        parts.put("Practical checks", jdbc.queryForList("""
                SELECT p.code AS "Code", p.title AS "Training", c.checked_on AS "Checked on", CASE WHEN c.passed THEN 'Works on their own' ELSE 'More practice needed' END AS "Result",
                       c.remark AS "Remark", c.checked_by_name AS "Checked by"
                  FROM lms_practical_check c JOIN lms_enrollments e ON e.id = c.enrollment_id JOIN lms_programs p ON p.id = e.program_id WHERE e.user_id = ? ORDER BY c.id""", userId));
        parts.put("Earlier and outside training", jdbc.queryForList("""
                SELECT title AS "Training", provider AS "Given by", completed_on AS "Completed", valid_until AS "Valid until", score || ' %' AS "Score", decided_by_name AS "Accepted by"
                  FROM lms_earlier_training WHERE user_id = ? AND status = 'ACCEPTED' ORDER BY completed_on, id""", userId));
        parts.put("Training the job role needs and that is not done", jdbc.queryForList("""
                SELECT p.code AS "Code", p.title AS "Training", CASE %s WHEN 'MISSING' THEN 'Not assigned' WHEN 'LATE' THEN 'Overdue' ELSE 'Open' END AS "State", e.due_date AS "Due"
                  FROM users u JOIN lms_job_role_training n ON n.designation_id = u.designation_id AND n.ended_at IS NULL JOIN lms_programs p ON p.id = n.program_id %s
                 WHERE u.id = ? AND (e.status IS NULL OR e.status NOT IN ('COMPLETED', 'WAIVED')) ORDER BY p.code""".formatted(JobRoleService.STATE, JobRoleService.LATEST), JobRoleService.today(), userId));
        String number = u.getEmployeeId() == null || u.getEmployeeId().isBlank() ? u.getUsername() : u.getEmployeeId();
        return FactsPdf.of(design.companyName(), design.sharedLogoImage(), "Training record", number, u.getFullName(), facts, parts, access.me().getFullName());
    }

    private static void fact(List<String[]> facts, String label, Object value) {
        String v = FactsPdf.text(value);
        if (!v.isBlank()) facts.add(new String[]{label, v});
    }

    private User person(Long id) { return users.findById(id).orElseThrow(() -> AppException.badRequest("Choose an existing person.")); }
}
