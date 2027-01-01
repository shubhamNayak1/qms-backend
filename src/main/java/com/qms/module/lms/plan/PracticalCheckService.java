package com.qms.module.lms.plan;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.entity.TrainingProgram;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.notify.TrainingMails;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.lms.service.EnrollmentService;
import com.qms.module.org.entity.Department;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/** On-the-job training: the trainee shows the work, and somebody who knows it confirms each task. */
@Service
@RequiredArgsConstructor
public class PracticalCheckService {

    private static final String WHOLE_WORK = "The whole work of this training";

    private final JdbcTemplate         jdbc;
    private final TrainingPlanAccess   access;
    private final EnrollmentService    enrollments;
    private final EnrollmentRepository rows;
    private final UserRepository       users;
    private final DepartmentRepository departments;
    private final TrainingMails        mails;
    private final ObjectMapper         json;

    public record Task(String task, boolean shown) {}

    /** @param shown one answer for each task of the course, in its order */
    public record Input(LocalDate checkedOn, List<Boolean> shown, Boolean passed, String remark) {}

    /** What waits for this person: practical checks, and inductions for HR and QA. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> waiting() {
        User me = access.me();
        List<Map<String, Object>> out = new ArrayList<>();
        if (Boolean.TRUE.equals(me.getIsSystem())) return out;
        Set<String> roles = new HashSet<>();
        me.getRoles().forEach(r -> roles.add(r.getName()));
        boolean qa = access.qaHead() || roles.contains("QA_MANAGER"), hr = qa || roles.contains("HR");
        for (Enrollment e : rows.findWithReviewer()) {
            if (e.getUserId().equals(me.getId())) continue;
            String kind = switch (e.getStatus()) {
                case PENDING_HR_REVIEW -> hr ? "HR" : null;
                case PENDING_QA_APPROVAL -> qa ? "QA" : null;
                default -> EnrollmentService.onTheJob(e.getProgram()) && !evidenceOpen(e.getId())
                        && mayCheck(me, users.findById(e.getUserId()).orElse(null), e.getProgram()) ? "PRACTICAL" : null;
            };
            if (kind == null) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("enrollmentId", e.getId()); m.put("kind", kind); m.put("userName", e.getUserName()); m.put("department", e.getUserDepartment());
            m.put("programCode", e.getProgram().getCode()); m.put("programTitle", e.getProgram().getTitle()); m.put("lastScore", e.getLastScore());
            m.put("startedOn", e.getStartedAt() == null ? null : e.getStartedAt().toLocalDate());
            m.put("dueDate", e.getDueDate());
            if (kind.equals("PRACTICAL")) { m.put("tasks", tasks(e.getProgram())); m.put("checks", history(e.getId())); }
            out.add(m);
        }
        return out;
    }

    /** The trainee feels ready and asks for the check. */
    @Audited(action = AuditAction.SUBMIT, module = AuditModule.TRAINING, entityType = "Enrollment", entityIdArgIndex = 0, description = "Practical check asked for")
    @Transactional
    public void ask(Long enrollmentId) {
        Enrollment e = find(enrollmentId);
        if (!EnrollmentService.onTheJob(e.getProgram())) throw AppException.badRequest("This training has no practical check.");
        if (e.getStatus() != EnrollmentStatus.IN_PROGRESS) throw AppException.badRequest("Start the training first, and wait while somebody else has it.");
        enrollments.requireReadyForCheck(e);
        enrollments.handTo(e, EnrollmentStatus.PENDING_REVIEW);
    }

    @Audited(action = AuditAction.APPROVE, module = AuditModule.TRAINING, entityType = "Enrollment", entityIdArgIndex = 0, description = "Practical check recorded")
    @Transactional
    public void record(Long enrollmentId, Input in) {
        Enrollment e = find(enrollmentId);
        User me = access.me();
        User trainee = users.findById(e.getUserId()).orElseThrow(() -> AppException.notFound("User", e.getUserId()));
        if (me.getId().equals(trainee.getId())) throw AppException.forbidden("Somebody else has to check your work.");
        if (!mayCheck(me, trainee, e.getProgram())) throw AppException.forbidden("The trainer, the department head, the person they report to or a training planner checks this.");
        if (!EnrollmentService.onTheJob(e.getProgram()) || e.getStatus() != EnrollmentStatus.PENDING_REVIEW || evidenceOpen(enrollmentId))
            throw AppException.badRequest("This training does not wait for a practical check.");

        LocalDate today = LocalDate.now(ZoneIds.app());
        if (in.checkedOn() == null) throw AppException.badRequest("Say on which day you saw the work.");
        if (in.checkedOn().isAfter(today)) throw AppException.badRequest("The day of the check cannot be in the future.");
        if (e.getStartedAt() != null && in.checkedOn().isBefore(e.getStartedAt().toLocalDate())) throw AppException.badRequest("The day of the check is before the training started.");
        List<String> names = tasks(e.getProgram());
        if (in.passed() == null || in.shown() == null || in.shown().size() != names.size() || in.shown().contains(null)) throw AppException.badRequest("Answer every task and choose the result.");
        if (in.passed() && in.shown().contains(false)) throw AppException.badRequest("A task was not shown correctly, so the result is: more practice needed.");
        String remark = in.remark() == null || in.remark().isBlank() ? null : in.remark().trim();
        if (!in.passed() && remark == null) throw AppException.badRequest("Write down what has to be practised.");

        List<Task> tasks = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) tasks.add(new Task(names.get(i), in.shown().get(i)));
        jdbc.update("INSERT INTO lms_practical_check (enrollment_id, checked_on, passed, tasks_json, remark, checked_by_id, checked_by_name, created_at) VALUES (?,?,?,?,?,?,?,?)",
                enrollmentId, in.checkedOn(), in.passed(), write(tasks), remark, me.getId(), me.getFullName(), ZoneIds.nowApp());
        AuditContextHolder.set(AuditContext.builder().description("Practical check of " + e.getUserName() + " in " + e.getProgram().getCode()
                + (in.passed() ? ": works on their own" : ": more practice needed. " + remark)).build());
        if (in.passed()) {
            enrollments.completeEnrollment(e, e.getLastScore());
        } else {
            e.setStatus(EnrollmentStatus.IN_PROGRESS);
            rows.save(e);
            mails.practiceNeeded(trainee, e.getProgram(), me.getFullName(), remark);
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> history(Long enrollmentId) {
        return jdbc.query("SELECT checked_on, passed, tasks_json, remark, checked_by_name FROM lms_practical_check WHERE enrollment_id = ? ORDER BY id DESC", (rs, n) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("checkedOn", rs.getDate(1).toLocalDate()); m.put("passed", rs.getBoolean(2)); m.put("tasks", read(rs.getString(3)));
            m.put("remark", rs.getString(4)); m.put("checkedBy", rs.getString(5));
            return m;
        }, enrollmentId);
    }

    private String write(List<Task> tasks) {
        try { return json.writeValueAsString(tasks); } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private List<Task> read(String text) {
        try { return json.readValue(text, new TypeReference<>() {}); } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    static List<String> tasks(TrainingProgram p) {
        List<String> names = p.getPracticalTasks() == null ? List.of() : p.getPracticalTasks().lines().map(String::trim).filter(s -> !s.isEmpty()).toList();
        return names.isEmpty() ? List.of(WHOLE_WORK) : names;
    }

    private boolean mayCheck(User me, User trainee, TrainingProgram p) {
        if (trainee == null || Boolean.TRUE.equals(me.getIsSystem())) return false;
        return access.plan() || me.getId().equals(trainee.getReportingManagerId()) || me.getId().equals(p.getTrainerId())
                || trainee.getDepartmentId() != null && departments.findByIdAndIsDeletedFalse(trainee.getDepartmentId()).map(Department::getHodUserId).filter(me.getId()::equals).isPresent()
                || rows.findTrainersOf(p.getId()).contains(me.getId());
    }

    /** Written evidence waits for the coordinator first. */
    private boolean evidenceOpen(Long enrollmentId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM lms_compliance_submissions WHERE enrollment_id = ? AND status = 'PENDING'", Integer.class, enrollmentId) > 0;
    }

    private Enrollment find(Long id) { return rows.findByIdAndIsDeletedFalse(id).orElseThrow(() -> AppException.notFound("Enrollment", id)); }
}
