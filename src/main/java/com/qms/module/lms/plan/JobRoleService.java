package com.qms.module.lms.plan;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.lms.dto.request.BulkEnrollmentRequest;
import com.qms.module.lms.service.EnrollmentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** Job roles with their description, the people in them and the training each role needs. */
@Slf4j
@Service
@RequiredArgsConstructor
public class JobRoleService {

    /** What a person has of a training: the newest assignment decides. */
    static final String LATEST = """
            LEFT JOIN LATERAL (SELECT e.id, e.status, e.due_date, e.completed_at FROM lms_enrollments e
                                WHERE e.user_id = u.id AND e.program_id = p.id AND NOT e.is_deleted ORDER BY e.id DESC LIMIT 1) e ON TRUE""";
    static final String STATE = """
            CASE WHEN e.status IN ('COMPLETED', 'WAIVED') THEN 'DONE' WHEN e.status IS NULL OR e.status IN ('CANCELLED', 'EXPIRED') THEN 'MISSING'
                 WHEN e.due_date < ? THEN 'LATE' ELSE 'OPEN' END""";
    private static final String PEOPLE = "u.designation_id = d.id AND NOT u.is_deleted AND u.is_active AND NOT COALESCE(u.is_system, FALSE)";

    private final JdbcTemplate       jdbc;
    private final TrainingPlanAccess access;
    private final EnrollmentService  enrollments;

    public record Need(Long programId, Integer dueWithinDays) {}

    public record Input(String title, String jobDescription, String responsibilities, Boolean active, List<Long> people, List<Need> training) {}

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        return jdbc.queryForList("""
                SELECT d.id AS "id", d.title AS "title", d.is_active AS "active", (SELECT COUNT(*) FROM users u WHERE %s) AS "people",
                       (SELECT COUNT(*) FROM lms_job_role_training n WHERE n.designation_id = d.id AND n.ended_at IS NULL) AS "trainings",
                       (SELECT COUNT(*) FROM lms_job_role_training n JOIN lms_programs p ON p.id = n.program_id JOIN users u ON %s %s
                         WHERE n.designation_id = d.id AND n.ended_at IS NULL AND %s IN ('MISSING', 'LATE')) AS "gaps"
                  FROM qms_designation d WHERE NOT d.is_deleted ORDER BY d.is_active DESC, d.title""".formatted(PEOPLE, PEOPLE, LATEST, STATE), today());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> get(Long id) {
        Map<String, Object> m = new LinkedHashMap<>(jdbc.queryForList("""
                SELECT id AS "id", title AS "title", is_active AS "active", job_description AS "jobDescription", responsibilities AS "responsibilities",
                       jd_updated_at AS "changedAt", updated_by AS "changedBy" FROM qms_designation WHERE id = ? AND NOT is_deleted""", id)
                .stream().findFirst().orElseThrow(() -> AppException.notFound("Job role", id)));
        m.put("training", jdbc.queryForList("""
                SELECT p.id AS "programId", p.code AS "code", p.title AS "title", n.due_within_days AS "dueWithinDays" FROM lms_job_role_training n
                  JOIN lms_programs p ON p.id = n.program_id WHERE n.designation_id = ? AND n.ended_at IS NULL ORDER BY p.code""", id));
        m.put("people", jdbc.queryForList("SELECT u.id AS \"id\", TRIM(CONCAT(u.first_name, ' ', u.last_name)) AS \"name\", u.username AS \"username\", u.department AS \"department\" "
                + "FROM users u JOIN qms_designation d ON d.id = ? WHERE " + PEOPLE + " ORDER BY 2", id));
        m.put("matrix", jdbc.queryForList("""
                SELECT u.id AS "userId", p.id AS "programId", %s AS "state", e.completed_at AS "completedAt", e.due_date AS "dueDate"
                  FROM lms_job_role_training n JOIN lms_programs p ON p.id = n.program_id JOIN qms_designation d ON d.id = n.designation_id JOIN users u ON %s %s
                 WHERE n.designation_id = ? AND n.ended_at IS NULL""".formatted(STATE, PEOPLE, LATEST), today(), id));
        return m;
    }

    /** Saves the role, its people and its training in one go. */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.TRAINING, entityType = "JobRole", description = "Job role saved")
    @Transactional
    public Map<String, Object> save(Long id, Input in) {
        String title = in.title() == null ? "" : in.title().trim();
        if (title.isEmpty()) throw AppException.badRequest("Give the job role a name.");
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT COUNT(*) > 0 FROM qms_designation WHERE LOWER(title) = LOWER(?) AND id <> COALESCE(?, -1) AND NOT is_deleted", Boolean.class, title, id)))
            throw AppException.conflict("There is already a job role with this name.");
        String me = access.me().getFullName();
        LocalDateTime now = ZoneIds.nowApp();
        if (id == null) {
            id = jdbc.queryForObject("""
                    INSERT INTO qms_designation (code, title, job_description, responsibilities, jd_updated_at, is_active, is_deleted, created_at, updated_at, created_by, updated_by)
                    VALUES ('JR-' || LPAD(CAST((SELECT COUNT(*) + 1 FROM qms_designation) AS varchar), 4, '0'), ?, ?, ?, ?, TRUE, FALSE, ?, ?, ?, ?) RETURNING id""",
                    Long.class, title, in.jobDescription(), in.responsibilities(), now, now, now, me, me);
        } else {
            jdbc.update("""
                    UPDATE qms_designation SET title = ?, is_active = ?, updated_at = ?, updated_by = ?,
                           jd_updated_at = CASE WHEN job_description IS DISTINCT FROM ? OR responsibilities IS DISTINCT FROM ? THEN ? ELSE jd_updated_at END,
                           job_description = ?, responsibilities = ? WHERE id = ?""",
                    title, !Boolean.FALSE.equals(in.active()), now, me, in.jobDescription(), in.responsibilities(), now, in.jobDescription(), in.responsibilities(), id);
        }
        Long role = id;
        if (in.training() != null) {
            Map<Long, Integer> want = new LinkedHashMap<>();
            for (Need n : in.training()) want.put(n.programId(), n.dueWithinDays() == null || n.dueWithinDays() < 1 ? 30 : n.dueWithinDays());
            for (Long old : jdbc.queryForList("SELECT program_id FROM lms_job_role_training WHERE designation_id = ? AND ended_at IS NULL", Long.class, role)) {
                Integer days = want.remove(old);
                if (days == null) jdbc.update("UPDATE lms_job_role_training SET ended_at = ?, ended_by = ? WHERE designation_id = ? AND program_id = ? AND ended_at IS NULL", now, me, role, old);
                else jdbc.update("UPDATE lms_job_role_training SET due_within_days = ? WHERE designation_id = ? AND program_id = ? AND ended_at IS NULL", days, role, old);
            }
            want.forEach((p, days) -> jdbc.update("INSERT INTO lms_job_role_training (designation_id, program_id, due_within_days, added_by, added_at) VALUES (?, ?, ?, ?, ?)", role, p, days, me, now));
        }
        if (in.people() != null) {
            jdbc.update("UPDATE users SET designation_id = NULL WHERE designation_id = ?", role);
            for (Long u : in.people()) jdbc.update("UPDATE users SET designation_id = ? WHERE id = ? AND NOT COALESCE(is_system, FALSE)", role, u);
        }
        com.qms.module.audit.context.AuditContextHolder.set(com.qms.module.audit.context.AuditContext.builder().entityType("JobRole").entityId(role).description("Job role saved: " + title).build());
        return get(role);
    }

    /** Assigns what the people of one role (or of all roles) are missing. */
    @Transactional
    public int assignMissing(Long role) {
        int count = 0;
        Map<Long, List<Map<String, Object>>> byProgram = new LinkedHashMap<>();
        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT p.id AS program, u.id AS person, MIN(n.due_within_days) AS days, MIN(d.title) AS role
                  FROM lms_job_role_training n JOIN lms_programs p ON p.id = n.program_id AND p.status IN ('ACTIVE', 'PLANNED') AND NOT p.is_deleted
                  JOIN qms_designation d ON d.id = n.designation_id AND d.is_active JOIN users u ON %s %s
                 WHERE n.ended_at IS NULL AND d.id = COALESCE(?, d.id) AND %s = 'MISSING' GROUP BY p.id, u.id ORDER BY p.id""".formatted(PEOPLE, LATEST, STATE), role, today()))
            byProgram.computeIfAbsent((Long) r.get("program"), k -> new ArrayList<>()).add(r);
        for (var e : byProgram.entrySet()) {
            Map<Object, List<Long>> byRole = new LinkedHashMap<>();
            Map<Object, Integer> days = new HashMap<>();
            for (var r : e.getValue()) {
                byRole.computeIfAbsent(r.get("role"), k -> new ArrayList<>()).add((Long) r.get("person"));
                days.put(r.get("role"), ((Number) r.get("days")).intValue());
            }
            for (var x : byRole.entrySet()) {
                BulkEnrollmentRequest q = new BulkEnrollmentRequest();
                q.setProgramId(e.getKey());
                q.setUserIds(x.getValue());
                q.setDueDate(today().plusDays(days.get(x.getKey())));
                q.setAssignmentReason("Needed for the job role " + x.getKey());
                count += enrollments.bulkEnroll(q).size();
            }
        }
        if (count > 0) log.info("Assigned {} trainings that job roles need", count);
        return count;
    }

    static LocalDate today() { return LocalDate.now(ZoneIds.app()); }
}
