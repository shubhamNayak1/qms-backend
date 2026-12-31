package com.qms.module.lms.overview;

import com.qms.common.exception.AppException;
import com.qms.module.dashboard.insights.CalendarSource;
import com.qms.module.dashboard.insights.HeadedDepartments;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.qms.module.dashboard.insights.SqlValues.nz;
import static com.qms.module.dashboard.insights.SqlValues.toDate;
import static com.qms.module.dashboard.insights.CalendarSource.event;

/** Training on the dashboard: the team of a department head, and due dates on the calendar. */
@Service
@Order(2)
@RequiredArgsConstructor
public class LmsDashboardService implements CalendarSource {

    private final EntityManager      em;
    private final OrgSecurityService orgSecurity;
    private final HeadedDepartments  heads;

    /** Training due: mine; the team's for a department head; everyone's for the site view. */
    @Override
    public List<Map<String, Object>> events(View v) {
        User me = v.me();
        LocalDate today = v.today();
        boolean viewAll = v.viewAll();
        Set<Long> hodOf = v.hodOf();
        List<Map<String, Object>> events = new ArrayList<>();
        String trWho = viewAll ? "" : !hodOf.isEmpty()
                ? " AND (e.user_id = :me OR u.department_id IN (:depts))" : " AND e.user_id = :me";
        jakarta.persistence.Query tq = em.createNativeQuery("""
            SELECT e.id, e.user_id, e.user_name, e.due_date, p.title, e.status, u.department_id, u.department
              FROM lms_enrollments e JOIN lms_programs p ON p.id = e.program_id
              LEFT JOIN users u ON u.id = e.user_id
             WHERE e.is_deleted = FALSE AND e.due_date IS NOT NULL
               AND e.status IN ('ENROLLED','ALLOCATED','IN_PROGRESS','RETRAINING','FAILED')""" + trWho);
        if (!viewAll) tq.setParameter("me", me.getId());
        if (!viewAll && !hodOf.isEmpty()) tq.setParameter("depts", hodOf);
        @SuppressWarnings("unchecked")
        List<Object[]> tr = tq.getResultList();
        for (Object[] t : tr) {
            boolean mine = me.getId().equals(((Number) t[1]).longValue());
            Map<String, Object> e = event("TR-" + t[0], toDate(t[3]), mine ? "TRAINING" : "TEAM_TRAINING",
                    "Training · " + nz((String) t[4]),
                    mine ? "Complete your training" : nz((String) t[2]) + " must complete", mine, today);
            e.put("ownerName", t[2]);
            e.put("department", t[7]);
            events.add(e);
        }
        return events;
    }

    /**
     * Training status of the members of the departments the caller heads:
     * one row per member (assigned / completed / overdue / due soon) and
     * the open assignments themselves. Empty with isHod=false otherwise.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> teamTraining() {
        User me = orgSecurity.currentUser().orElseThrow(() -> AppException.forbidden("Authentication required."));
        Set<Long> hodOf = heads.of(me);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("isHod", !hodOf.isEmpty());
        if (hodOf.isEmpty()) {
            out.put("members", List.of());
            out.put("items", List.of());
            return out;
        }
        LocalDate today = LocalDate.now();
        @SuppressWarnings("unchecked")
        List<Object[]> users = em.createNativeQuery("""
            SELECT u.id, u.first_name, u.last_name, u.username, u.designation
              FROM users u WHERE u.is_deleted = FALSE AND u.is_active = TRUE
               AND u.department_id IN (:depts) AND u.id <> :me ORDER BY u.first_name""")
                .setParameter("depts", hodOf).setParameter("me", me.getId()).getResultList();
        Map<Long, Map<String, Object>> members = new LinkedHashMap<>();
        for (Object[] u : users) {
            Map<String, Object> m = new LinkedHashMap<>();
            String name = (nz((String) u[1]) + " " + nz((String) u[2])).trim();
            m.put("id", ((Number) u[0]).longValue());
            m.put("name", name.isEmpty() ? u[3] : name);
            m.put("designation", nz((String) u[4]));
            m.put("assigned", 0L); m.put("completed", 0L); m.put("open", 0L);
            m.put("overdue", 0L); m.put("dueSoon", 0L);
            members.put(((Number) u[0]).longValue(), m);
        }
        List<Map<String, Object>> items = new ArrayList<>();
        if (!members.isEmpty()) {
            @SuppressWarnings("unchecked")
            List<Object[]> rows = em.createNativeQuery("""
                SELECT e.id, e.user_id, p.title, p.code, e.status, e.due_date, e.progress_percent, p.is_mandatory, e.coaching_needed AND e.coached_at IS NULL
                  FROM lms_enrollments e JOIN lms_programs p ON p.id = e.program_id
                 WHERE e.is_deleted = FALSE AND e.status NOT IN ('CANCELLED','EXPIRED','RETRAINING') AND e.user_id IN (:users)
                 ORDER BY e.due_date NULLS LAST""")
                    .setParameter("users", members.keySet()).getResultList();
            for (Object[] r : rows) {
                Long uid = ((Number) r[1]).longValue();
                Map<String, Object> m = members.get(uid);
                String status = (String) r[4];
                LocalDate due = toDate(r[5]);
                boolean done = "COMPLETED".equals(status) || "WAIVED".equals(status);
                boolean late = !done && due != null && due.isBefore(today);
                boolean soon = !done && due != null && !due.isBefore(today) && !due.isAfter(today.plusDays(14));
                m.merge("assigned", 1L, (a, b) -> (Long) a + (Long) b);
                if (done) m.merge("completed", 1L, (a, b) -> (Long) a + (Long) b);
                else m.merge("open", 1L, (a, b) -> (Long) a + (Long) b);
                if (late) m.merge("overdue", 1L, (a, b) -> (Long) a + (Long) b);
                if (soon) m.merge("dueSoon", 1L, (a, b) -> (Long) a + (Long) b);
                if (!done) {
                    Map<String, Object> it = new LinkedHashMap<>();
                    it.put("id", ((Number) r[0]).longValue());
                    it.put("userId", uid);
                    it.put("userName", m.get("name"));
                    it.put("programTitle", r[2]);
                    it.put("programCode", r[3]);
                    it.put("status", status);
                    it.put("dueDate", due == null ? null : due.toString());
                    it.put("daysLeft", due == null ? null : ChronoUnit.DAYS.between(today, due));
                    it.put("overdue", late);
                    it.put("progress", r[6] == null ? 0 : ((Number) r[6]).intValue());
                    it.put("mandatory", Boolean.TRUE.equals(r[7]));
                    it.put("coachingOpen", Boolean.TRUE.equals(r[8]));
                    items.add(it);
                }
            }
        }
        members.values().forEach(m -> {
            long a = (Long) m.get("assigned"), c = (Long) m.get("completed");
            m.put("compliance", a == 0 ? null : Math.round(c * 1000.0 / a) / 10.0);
        });
        out.put("members", new ArrayList<>(members.values()));
        out.put("items", items);
        return out;
    }
}
