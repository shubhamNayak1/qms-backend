package com.qms.module.dashboard.insights;

import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/**
 * Data behind the dashboard's insight charts and the personal calendar.
 *
 * Everything is read with native SQL over the five QMS record tables
 * (CAPA, Deviation, Incident, Market Complaint, Change Control), the
 * department comment / action-item tables, CAPA effectiveness checks and
 * LMS enrolments. A record's deadline is the approved extension date, else
 * its target completion / due date, else creation date + the module's
 * target-completion-days policy (tcd_policies).
 */
@Service
@RequiredArgsConstructor
public class DashboardInsightsService {

    private final EntityManager      em;
    private final OrgSecurityService orgSecurity;

    private static final String[][] MODULES = {
        {"CAPA",             "qms_capa"},
        {"DEVIATION",        "qms_deviation"},
        {"INCIDENT",         "qms_incident"},
        {"MARKET_COMPLAINT", "qms_market_complaint"},
        {"CHANGE_CONTROL",   "qms_change_control"},
    };

    /** Statuses that are no longer "open work". */
    private static final String NOT_OPEN =
        "('CLOSED','CANCELLED','REJECTED','DEVIATION_SPAWNED','EFFECTIVENESS_PENDING','EFFECTIVENESS_REVIEW','EFFECTIVENESS_VERIFIED')";
    private static final String CLOSED_SET =
        "('CLOSED','EFFECTIVENESS_PENDING','EFFECTIVENESS_REVIEW','EFFECTIVENESS_VERIFIED')";

    /** Union of the five record tables with a computed deadline. */
    private static String recordsSql() {
        StringJoiner u = new StringJoiner("\nUNION ALL\n");
        for (String[] m : MODULES) {
            u.add("""
                SELECT '%1$s' AS record_type, r.id, r.record_number, r.title, r.status, r.priority,
                       r.department_id, r.department, r.raised_by_id, r.raised_by_name, r.created_at, r.closed_date,
                       r.assigned_to_id, r.assigned_to_name,
                       COALESCE(CASE WHEN r.target_date_extension_status = 'APPROVED' THEN r.target_date_extension_date END,
                                r.target_completion_date, r.due_date,
                                CAST(r.created_at + COALESCE(
                                    (SELECT p.max_days FROM tcd_policies p WHERE p.module_key = '%1$s' AND p.is_deleted = FALSE), 30)
                                    * INTERVAL '1 day' AS date)
                       ) AS deadline
                  FROM %2$s r
                 WHERE r.is_deleted = FALSE""".formatted(m[0], m[1]));
        }
        return "(" + u + ")";
    }

    // ── Scope ──────────────────────────────────────────────────────────

    record Scope(User me, boolean siteWide, Long deptId, String label, Set<Long> hodOfDepts) {}

    Scope scope() {
        User me = orgSecurity.currentUser().orElseThrow(() -> AppException.forbidden("Authentication required."));
        boolean admin = orgSecurity.isSuperAdmin() || me.getRoles().stream()
                .anyMatch(r -> Set.of("ADMIN", "SUPER_ADMIN", "QA_MANAGER", "AUDITOR", "QA", "QA_HEAD", "RA", "SITE_HEAD")
                        .contains(r.getName()));
        boolean siteWide = admin || orgSecurity.isUserQaHead(me) || orgSecurity.isUserQaReviewer(me)
                || orgSecurity.isUserRa(me) || orgSecurity.isUserSiteHead(me);
        @SuppressWarnings("unchecked")
        List<Object> hod = em.createNativeQuery(
                "SELECT id FROM departments WHERE hod_user_id = :u AND is_deleted = FALSE")
                .setParameter("u", me.getId()).getResultList();
        Set<Long> hodOf = new HashSet<>();
        hod.forEach(o -> hodOf.add(((Number) o).longValue()));
        String label = siteWide ? "All departments"
                : me.getDepartment() != null ? me.getDepartment() + " department" : "Your records";
        return new Scope(me, siteWide, me.getDepartmentId(), label, hodOf);
    }

    private static String scopeWhere(Scope s) {
        if (s.siteWide()) return "TRUE";
        if (s.deptId() != null) return "(r.department_id = :dept OR r.raised_by_id = :uid)";
        return "r.raised_by_id = :uid";
    }

    private static void bindScope(jakarta.persistence.Query q, Scope s) {
        if (s.siteWide()) return;
        if (s.deptId() != null) q.setParameter("dept", s.deptId());
        q.setParameter("uid", s.me().getId());
    }

    // ── Insights ───────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Map<String, Object> insights() { return insights(null); }

    @Transactional(readOnly = true)
    public Map<String, Object> insights(String module) {
        Scope s = scope();
        LocalDate today = LocalDate.now();
        String mod = module == null || module.isBlank() ? null : module.trim().toUpperCase();
        if (mod != null && java.util.Arrays.stream(MODULES).noneMatch(m -> m[0].equals(mod)))
            throw AppException.badRequest("Unknown module: " + module);
        String base = recordsSql() + " r WHERE " + scopeWhere(s)
                + (mod == null ? "" : " AND r.record_type = '" + mod + "'");

        @SuppressWarnings("unchecked")
        List<Object[]> rows = bound(em.createNativeQuery(
                "SELECT r.record_type, r.status, r.department, r.created_at, r.closed_date, r.deadline FROM " + base), s)
                .getResultList();

        Set<String> notOpen = Set.of("CLOSED", "CANCELLED", "REJECTED", "DEVIATION_SPAWNED",
                "EFFECTIVENESS_PENDING", "EFFECTIVENESS_REVIEW", "EFFECTIVENESS_VERIFIED");
        Set<String> closedSet = Set.of("CLOSED", "EFFECTIVENESS_PENDING", "EFFECTIVENESS_REVIEW", "EFFECTIVENESS_VERIFIED");

        // 12-week raised vs closed trend (weeks start Monday).
        LocalDate firstWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(11);
        long[] raised = new long[12], closed = new long[12];

        Map<String, long[]> byModule = new LinkedHashMap<>();   // open, overdue, closed
        for (String[] m : MODULES) byModule.put(m[0], new long[3]);
        Map<String, Long> stageMix = new LinkedHashMap<>();
        long[] aging = new long[4];                             // 0-7, 8-30, 31-60, 60+
        Map<String, long[]> byDept = new TreeMap<>();           // open, overdue
        long open = 0, overdue = 0, dueThisWeek = 0, closedThisMonth = 0, closedLastMonth = 0;
        long closed90 = 0, onTime90 = 0, daysToCloseSum = 0;
        LocalDate weekEnd = today.plusDays(7);
        LocalDate monthStart = today.withDayOfMonth(1);
        LocalDate lastMonthStart = monthStart.minusMonths(1);

        for (Object[] r : rows) {
            String type = (String) r[0];
            String status = (String) r[1];
            String dept = r[2] == null ? "No department" : (String) r[2];
            LocalDate created = toDate(r[3]);
            LocalDate closedOn = toDate(r[4]);
            LocalDate deadline = toDate(r[5]);
            boolean isOpen = !notOpen.contains(status);
            boolean isClosed = closedSet.contains(status);

            if (created != null && !created.isBefore(firstWeek)) {
                int w = (int) (ChronoUnit.DAYS.between(firstWeek, created) / 7);
                if (w >= 0 && w < 12) raised[w]++;
            }
            if (isClosed && closedOn != null && !closedOn.isBefore(firstWeek)) {
                int w = (int) (ChronoUnit.DAYS.between(firstWeek, closedOn) / 7);
                if (w >= 0 && w < 12) closed[w]++;
            }

            long[] modRow = byModule.get(type);
            if (isOpen) {
                open++;
                modRow[0]++;
                boolean late = deadline != null && deadline.isBefore(today);
                if (late) { overdue++; modRow[1]++; }
                if (deadline != null && !deadline.isBefore(today) && !deadline.isAfter(weekEnd)) dueThisWeek++;
                stageMix.merge(status, 1L, Long::sum);
                long age = created == null ? 0 : ChronoUnit.DAYS.between(created, today);
                aging[age <= 7 ? 0 : age <= 30 ? 1 : age <= 60 ? 2 : 3]++;
                long[] d = byDept.computeIfAbsent(dept, k -> new long[2]);
                d[0]++;
                if (late) d[1]++;
            }
            if (isClosed) {
                modRow[2]++;
                if (closedOn != null) {
                    if (!closedOn.isBefore(monthStart)) closedThisMonth++;
                    else if (!closedOn.isBefore(lastMonthStart)) closedLastMonth++;
                    if (!closedOn.isBefore(today.minusDays(90))) {
                        closed90++;
                        if (deadline == null || !closedOn.isAfter(deadline)) onTime90++;
                        if (created != null) daysToCloseSum += ChronoUnit.DAYS.between(created, closedOn);
                    }
                }
            }
        }

        List<Map<String, Object>> trend = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            trend.add(Map.of("weekStart", firstWeek.plusWeeks(i).toString(), "raised", raised[i], "closed", closed[i]));
        }
        List<Map<String, Object>> modules = new ArrayList<>();
        byModule.forEach((k, v) -> modules.add(Map.of("module", k, "open", v[0], "overdue", v[1], "closed", v[2])));
        List<Map<String, Object>> stages = new ArrayList<>();
        stageMix.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                .forEach(e -> stages.add(Map.of("status", e.getKey(), "count", e.getValue())));
        String[] agingLabels = {"0–7 days", "8–30 days", "31–60 days", "60+ days"};
        List<Map<String, Object>> agingOut = new ArrayList<>();
        for (int i = 0; i < 4; i++) agingOut.add(Map.of("bucket", agingLabels[i], "count", aging[i]));
        List<Map<String, Object>> depts = new ArrayList<>();
        byDept.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]))
                .forEach(e -> depts.add(Map.of("department", e.getKey(), "open", e.getValue()[0], "overdue", e.getValue()[1])));

        Map<String, Object> kpis = new LinkedHashMap<>();
        kpis.put("open", open);
        kpis.put("overdue", overdue);
        kpis.put("dueThisWeek", dueThisWeek);
        kpis.put("closedThisMonth", closedThisMonth);
        kpis.put("closedLastMonth", closedLastMonth);
        kpis.put("closedLast90", closed90);
        kpis.put("onTimeRate", closed90 == 0 ? null : Math.round(onTime90 * 1000.0 / closed90) / 10.0);
        kpis.put("avgDaysToClose", closed90 == 0 ? null : Math.round(daysToCloseSum * 10.0 / closed90) / 10.0);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scope", s.label());
        out.put("kpis", kpis);
        out.put("weeklyTrend", trend);
        out.put("byModule", modules);
        out.put("openByStage", stages);
        out.put("aging", agingOut);
        out.put("byDepartment", depts);
        return out;
    }

    // ── Calendar ───────────────────────────────────────────────────────

    /**
     * Open work with a date, scoped by who is asking:
     * <ul>
     *   <li>Admin (SUPER_ADMIN / ADMIN), QA head and site head: every deadline on the site.</li>
     *   <li>HOD: everything their department owes or owns, plus their own.</li>
     *   <li>Everyone: what touches them — records waiting on them, raised by
     *       or assigned to them, their training, audits they lead, documents
     *       they own or wrote, and department comments they must answer.</li>
     * </ul>
     * {@code mine} marks items that are the caller's own to act on or own.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> calendar() {
        Scope s = scope();
        User me = s.me();
        LocalDate today = LocalDate.now();
        boolean qaHead = orgSecurity.isUserQaHead(me);
        boolean qaReviewer = orgSecurity.isUserQaReviewer(me);
        boolean deptReviewer = Boolean.TRUE.equals(me.getIsDeptReviewer());
        // Site-wide view: admins, the QA head and the site head.
        boolean viewAll = orgSecurity.isSuperAdmin() || qaHead || orgSecurity.isUserSiteHead(me)
                || me.getRoles().stream().anyMatch(r -> Set.of("ADMIN", "SUPER_ADMIN", "QA_HEAD", "SITE_HEAD").contains(r.getName()));
        Set<Long> hodOf = s.hodOfDepts();
        Actor ctx = actor(s);
        String calScope = viewAll ? "SITE" : !hodOf.isEmpty() ? "DEPARTMENT" : "PERSONAL";

        // Department names the caller heads — documents carry a name, not an id.
        Set<String> hodDeptNames = new HashSet<>();
        if (!hodOf.isEmpty()) {
            @SuppressWarnings("unchecked")
            List<Object[]> dn = em.createNativeQuery(
                    "SELECT name, code FROM departments WHERE id IN (:ids)").setParameter("ids", hodOf).getResultList();
            for (Object[] d : dn) {
                if (d[0] != null) hodDeptNames.add(((String) d[0]).trim().toLowerCase());
                if (d[1] != null) hodDeptNames.add(((String) d[1]).trim().toLowerCase());
            }
        }

        List<Map<String, Object>> events = new ArrayList<>();

        // 1 · Open records.
        @SuppressWarnings("unchecked")
        List<Object[]> recs = em.createNativeQuery(
                "SELECT r.record_type, r.id, r.record_number, r.title, r.status, r.priority, r.department_id, "
              + "r.department, r.raised_by_id, r.raised_by_name, r.deadline, r.assigned_to_id, r.assigned_to_name FROM "
              + recordsSql() + " r WHERE r.status NOT IN " + NOT_OPEN).getResultList();
        for (Object[] r : recs) {
            String type = (String) r[0];
            Long id = ((Number) r[1]).longValue();
            String status = (String) r[4];
            Long dept = r[6] == null ? null : ((Number) r[6]).longValue();
            Long raiser = r[8] == null ? null : ((Number) r[8]).longValue();
            Long assignee = r[11] == null ? null : ((Number) r[11]).longValue();
            LocalDate deadline = toDate(r[10]);
            String waitingOn = waitingOn(type, status);
            boolean mineToAct = isMyAction(ctx, type, status, dept, raiser);
            boolean raisedByMe = me.getId().equals(raiser);
            boolean assignedToMe = me.getId().equals(assignee);
            boolean team = dept != null && hodOf.contains(dept);
            if (!mineToAct && !raisedByMe && !assignedToMe && !team && !viewAll) continue;

            boolean mine = mineToAct || raisedByMe || assignedToMe;
            String kind = mineToAct ? "ACTION" : assignedToMe ? "ASSIGNED" : raisedByMe ? "RECORD_DUE"
                        : team ? "TEAM_RECORD" : "SITE_RECORD";
            String who = r[12] != null ? " · assigned to " + r[12] : " · raised by " + nz((String) r[9]);
            String subtitle = mineToAct ? "Your action: " + waitingOn
                            : assignedToMe ? "Assigned to you · waiting on " + waitingOn
                            : "Waiting on " + waitingOn + (raisedByMe ? "" : who);
            Map<String, Object> e = event("REC-" + type + "-" + id, deadline, kind,
                    (String) r[2] + " · " + nz((String) r[3]), subtitle, mine, today);
            e.put("recordType", type);
            e.put("recordId", id);
            e.put("recordNumber", r[2]);
            e.put("status", status);
            e.put("priority", r[5]);
            e.put("ownerName", mineToAct ? fullName(me) : r[12] != null ? r[12] : r[9]);
            e.put("department", r[7]);
            events.add(e);
        }

        // 2 · Department comments and action items owed by a department.
        boolean myDeptComments = deptReviewer && me.getDepartmentId() != null;
        if (viewAll || !hodOf.isEmpty() || myDeptComments) {
            Set<Long> owed = new HashSet<>(hodOf);
            if (myDeptComments) owed.add(me.getDepartmentId());
            String where = viewAll ? "" : " AND c.department_id IN (:depts)";
            jakarta.persistence.Query q = em.createNativeQuery("""
                SELECT c.id, c.record_type, c.record_id, c.department_name, c.target_date, c.department_id
                  FROM qms_department_comments c
                 WHERE c.is_deleted = FALSE AND c.status = 'PENDING'""" + where);
            if (!viewAll) q.setParameter("depts", owed);
            @SuppressWarnings("unchecked")
            List<Object[]> dc = q.getResultList();
            for (Object[] c : dc) {
                Long d = c[5] == null ? null : ((Number) c[5]).longValue();
                boolean mine = d != null && (hodOf.contains(d) || (myDeptComments && d.equals(me.getDepartmentId())));
                Map<String, Object> e = event("DC-" + c[0], toDate(c[4]), "DEPT_COMMENT",
                        "Department comment due · " + recordLabel((String) c[1], c[2]),
                        nz((String) c[3]) + " must respond", mine, today);
                e.put("recordType", c[1]);
                e.put("recordId", ((Number) c[2]).longValue());
                e.put("department", c[3]);
                events.add(e);
            }
            if (viewAll || !hodOf.isEmpty()) {
                String aiWhere = viewAll ? "" : " AND c.department_id IN (:depts)";
                jakarta.persistence.Query aq = em.createNativeQuery("""
                    SELECT a.id, c.record_type, c.record_id, c.department_name, COALESCE(a.extension_date, a.target_date),
                           a.description, c.department_id
                      FROM qms_department_action_items a
                      JOIN qms_department_comments c ON c.id = a.dept_comment_id
                     WHERE a.is_deleted = FALSE AND a.status = 'PENDING'""" + aiWhere);
                if (!viewAll) aq.setParameter("depts", hodOf);
                @SuppressWarnings("unchecked")
                List<Object[]> ai = aq.getResultList();
                for (Object[] a : ai) {
                    Long d = a[6] == null ? null : ((Number) a[6]).longValue();
                    Map<String, Object> e = event("AI-" + a[0], toDate(a[4]), "ACTION_ITEM",
                            "Action item · " + recordLabel((String) a[1], a[2]),
                            stripHtml(nz((String) a[5])), d != null && hodOf.contains(d), today);
                    e.put("recordType", a[1]);
                    e.put("recordId", ((Number) a[2]).longValue());
                    e.put("department", a[3]);
                    events.add(e);
                }
            }
        }

        // 3 · CAPA effectiveness checks (Head QA / QA, the CAPA raiser, or admin).
        @SuppressWarnings("unchecked")
        List<Object[]> eff = em.createNativeQuery("""
            SELECT a.id, a.capa_id, c.record_number, a.sequence_no, a.due_date, c.raised_by_id, c.department, c.department_id
              FROM qms_capa_assessments a JOIN qms_capa c ON c.id = a.capa_id
             WHERE a.is_deleted = FALSE AND a.status = 'PENDING' AND c.is_deleted = FALSE""").getResultList();
        for (Object[] a : eff) {
            Long d = a[7] == null ? null : ((Number) a[7]).longValue();
            boolean mine = qaHead || qaReviewer || me.getId().equals(a[5] == null ? null : ((Number) a[5]).longValue());
            boolean team = d != null && hodOf.contains(d);
            if (!mine && !team && !viewAll) continue;
            Map<String, Object> e = event("EC-" + a[0], toDate(a[4]), "EFFECTIVENESS",
                    "Effectiveness check #" + a[3] + " · " + a[2], "CAPA effectiveness review", mine, today);
            e.put("recordType", "CAPA");
            e.put("recordId", ((Number) a[1]).longValue());
            e.put("recordNumber", a[2]);
            e.put("department", a[6]);
            events.add(e);
        }

        // 4 · Training due — mine; the team's for an HOD; everyone's for an admin.
        List<Map<String, Object>> teamMembers = new ArrayList<>();
        if (!hodOf.isEmpty()) {
            @SuppressWarnings("unchecked")
            List<Object[]> members = em.createNativeQuery("""
                SELECT u.id, u.first_name, u.last_name, u.username, u.designation
                  FROM users u WHERE u.is_deleted = FALSE AND u.is_active = TRUE
                   AND u.department_id IN (:depts) AND u.id <> :me ORDER BY u.first_name""")
                    .setParameter("depts", hodOf).setParameter("me", me.getId()).getResultList();
            for (Object[] m : members) {
                String name = (nz((String) m[1]) + " " + nz((String) m[2])).trim();
                teamMembers.add(Map.of("id", ((Number) m[0]).longValue(),
                        "name", name.isEmpty() ? m[3] : name, "designation", nz((String) m[4])));
            }
        }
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

        // 5 · Audits on the programme — lead auditor; QA and admin see all.
        @SuppressWarnings("unchecked")
        List<Object[]> au = em.createNativeQuery("""
            SELECT a.id, a.record_number, a.title, a.audit_type, a.scheduled_date, a.status, a.lead_auditor_id, a.lead_auditor_name
              FROM qms_audit_schedule a
             WHERE a.is_deleted = FALSE AND a.status IN ('PLANNED','IN_PROGRESS') AND a.scheduled_date IS NOT NULL""")
                .getResultList();
        for (Object[] a : au) {
            boolean lead = a[6] != null && me.getId().equals(((Number) a[6]).longValue());
            if (!lead && !viewAll && !qaHead && !qaReviewer) continue;
            String type = a[3] == null ? "" : ((String) a[3]).replace('_', ' ').toLowerCase();
            Map<String, Object> e = event("AU-" + a[0], toDate(a[4]), "AUDIT",
                    "Audit · " + nz((String) a[2]),
                    (lead ? "You lead this " : "Lead " + nz((String) a[7]) + " · ") + type + " audit"
                            + ("IN_PROGRESS".equals(a[5]) ? " · in progress" : ""),
                    lead, today);
            e.put("recordNumber", a[1]);
            e.put("ownerName", a[7]);
            e.put("link", "AUDIT");
            events.add(e);
        }

        // 6 · Document periodic reviews — owner / author; the department's
        //     for an HOD; every effective document for an admin.
        @SuppressWarnings("unchecked")
        List<Object[]> docs = em.createNativeQuery("""
            SELECT d.id, d.doc_number, d.title, d.review_date, d.owner_id, d.author_id, d.owner_name, d.department
              FROM dms_documents d
             WHERE d.is_deleted = FALSE AND d.status = 'EFFECTIVE' AND d.review_date IS NOT NULL
               AND d.review_date <= :horizon""")
                .setParameter("horizon", today.plusYears(1)).getResultList();
        for (Object[] d : docs) {
            Long owner = d[4] == null ? null : ((Number) d[4]).longValue();
            Long author = d[5] == null ? null : ((Number) d[5]).longValue();
            boolean mine = me.getId().equals(owner) || (owner == null && me.getId().equals(author));
            boolean team = d[7] != null && hodDeptNames.contains(((String) d[7]).trim().toLowerCase());
            if (!mine && !team && !viewAll) continue;
            Map<String, Object> e = event("DOC-" + d[0], toDate(d[3]), "DOC_REVIEW",
                    "Document review · " + d[1] + " " + nz((String) d[2]),
                    mine ? "Periodic review of a document you own" : "Owner " + nz((String) d[6]), mine, today);
            e.put("recordNumber", d[1]);
            e.put("ownerName", d[6]);
            e.put("department", d[7]);
            e.put("link", "DOCUMENT");
            e.put("documentId", ((Number) d[0]).longValue());
            events.add(e);
        }

        events.sort(Comparator.comparing((Map<String, Object> e) -> (String) e.getOrDefault("date", "9999-12-31")));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scope", calScope);
        out.put("isHod", !hodOf.isEmpty());
        out.put("isAdmin", viewAll);
        out.put("teamMembers", teamMembers);
        out.put("departments", events.stream().map(e -> (String) e.get("department"))
                .filter(Objects::nonNull).filter(n -> !n.isBlank()).distinct().sorted().toList());
        out.put("events", events);
        return out;
    }

    // ── helpers ───────────────────────────────────────────────────────


    // ── Who acts next ──────────────────────────────────────────────────

    record Actor(User me, boolean qaHead, boolean qaReviewer, boolean ra, boolean siteHead,
                 boolean deptReviewer, Set<Long> hodOf) {}

    Actor actor(Scope s) {
        User me = s.me();
        return new Actor(me, orgSecurity.isUserQaHead(me), orgSecurity.isUserQaReviewer(me),
                orgSecurity.isUserRa(me), orgSecurity.isUserSiteHead(me),
                Boolean.TRUE.equals(me.getIsDeptReviewer()), s.hodOfDepts());
    }

    /** True when the record's current stage is waiting on this user. */
    static boolean isMyAction(Actor a, String type, String status, Long dept, Long raiser) {
        User me = a.me();
        return switch (status) {
            case "DRAFT", "REOPENED" -> me.getId().equals(raiser);
            case "PENDING_REVIEW" -> a.deptReviewer() && dept != null && dept.equals(me.getDepartmentId())
                                     && !me.getId().equals(raiser);
            case "PENDING_HOD" -> dept != null && a.hodOf().contains(dept);
            case "PENDING_VERIFICATION" -> "CHANGE_CONTROL".equals(type) ? a.qaReviewer()
                                           : (dept != null && a.hodOf().contains(dept));
            case "PENDING_QA_REVIEW", "PENDING_INVESTIGATION", "PENDING_VERIFICATION_REVIEW",
                 "PENDING_CUSTOMER_COMMENT" -> a.qaReviewer() && !me.getId().equals(raiser);
            case "PENDING_HEAD_QA", "PENDING_ATTACHMENTS" -> a.qaHead();
            case "PENDING_SITE_HEAD" -> a.siteHead();
            case "PENDING_RA_REVIEW" -> a.ra();
            default -> false;
        };
    }

    // ── Worklist meta (per module) ─────────────────────────────────────

    /**
     * Per-record working facts for one module's list: the computed
     * deadline, overdue flag, age, who it is waiting on and whether that
     * is the caller. Keyed by record id; the list endpoint itself still
     * decides which records the caller may see.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> worklist(String module) {
        String mod = module == null ? "" : module.trim().toUpperCase();
        if (java.util.Arrays.stream(MODULES).noneMatch(m -> m[0].equals(mod)))
            throw AppException.badRequest("Unknown module: " + module);
        Scope s = scope();
        Actor a = actor(s);
        LocalDate today = LocalDate.now();
        Set<String> notOpen = Set.of("CLOSED", "CANCELLED", "REJECTED", "DEVIATION_SPAWNED",
                "EFFECTIVENESS_PENDING", "EFFECTIVENESS_REVIEW", "EFFECTIVENESS_VERIFIED");

        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(
                "SELECT r.id, r.status, r.department_id, r.raised_by_id, r.created_at, r.closed_date, r.deadline FROM "
              + recordsSql() + " r WHERE r.record_type = '" + mod + "'").getResultList();

        Map<String, Object> byId = new LinkedHashMap<>();
        long mine = 0, raisedByMe = 0, overdue = 0;
        for (Object[] r : rows) {
            long id = ((Number) r[0]).longValue();
            String status = (String) r[1];
            Long dept = r[2] == null ? null : ((Number) r[2]).longValue();
            Long raiser = r[3] == null ? null : ((Number) r[3]).longValue();
            LocalDate created = toDate(r[4]);
            LocalDate closedOn = toDate(r[5]);
            LocalDate deadline = toDate(r[6]);
            boolean open = !notOpen.contains(status);
            boolean myAction = open && isMyAction(a, mod, status, dept, raiser);
            boolean byMe = a.me().getId().equals(raiser);
            boolean late = open && deadline != null && deadline.isBefore(today);
            LocalDate end = open || closedOn == null ? today : closedOn;

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("deadline", deadline == null ? null : deadline.toString());
            m.put("overdue", late);
            m.put("daysLeft", open && deadline != null ? ChronoUnit.DAYS.between(today, deadline) : null);
            m.put("ageDays", created == null ? null : ChronoUnit.DAYS.between(created, end));
            m.put("open", open);
            m.put("waitingOn", open ? waitingOn(mod, status) : null);
            m.put("myAction", myAction);
            m.put("raisedByMe", byMe);
            byId.put(String.valueOf(id), m);
            // Counts follow the same scope as the insights KPIs.
            boolean inScope = s.siteWide() || byMe || (dept != null && dept.equals(s.deptId()));
            if (myAction) mine++;
            if (byMe && open) raisedByMe++;
            if (late && inScope) overdue++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("module", mod);
        out.put("myActionCount", mine);
        out.put("raisedByMeOpenCount", raisedByMe);
        out.put("overdueCount", overdue);
        out.put("records", byId);
        return out;
    }


    // ── Team training (HOD) ────────────────────────────────────────────

    /**
     * Training status of the members of the departments the caller heads:
     * one row per member (assigned / completed / overdue / due soon) and
     * the open assignments themselves. Empty with isHod=false otherwise.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> teamTraining() {
        Scope s = scope();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("isHod", !s.hodOfDepts().isEmpty());
        if (s.hodOfDepts().isEmpty()) {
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
                .setParameter("depts", s.hodOfDepts()).setParameter("me", s.me().getId()).getResultList();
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
                SELECT e.id, e.user_id, p.title, p.code, e.status, e.due_date, e.progress_percent, p.is_mandatory
                  FROM lms_enrollments e JOIN lms_programs p ON p.id = e.program_id
                 WHERE e.is_deleted = FALSE AND e.status <> 'CANCELLED' AND e.user_id IN (:users)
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

    private jakarta.persistence.Query bound(jakarta.persistence.Query q, Scope s) { bindScope(q, s); return q; }

    private static Map<String, Object> event(String id, LocalDate date, String kind, String title,
                                             String subtitle, boolean mine, LocalDate today) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("id", id);
        e.put("date", date == null ? null : date.toString());
        e.put("kind", kind);
        e.put("title", title);
        e.put("subtitle", subtitle);
        e.put("mine", mine);
        e.put("overdue", date != null && date.isBefore(today));
        return e;
    }

    static String waitingOn(String type, String status) {
        return switch (status) {
            case "DRAFT", "REOPENED" -> "initiator";
            case "PENDING_REVIEW" -> "peer review";
            case "PENDING_HOD" -> "HOD assessment";
            case "PENDING_QA_REVIEW" -> "QA evaluation";
            case "PENDING_INVESTIGATION" -> "QA investigation";
            case "PENDING_DEPT_COMMENT" -> "department comments";
            case "PENDING_RA_REVIEW" -> "RA evaluation";
            case "PENDING_CUSTOMER_COMMENT" -> "customer comment";
            case "PENDING_SITE_HEAD" -> "Site Head";
            case "PENDING_HEAD_QA" -> "Head QA approval";
            case "PENDING_ATTACHMENTS" -> "department attachments";
            case "PENDING_VERIFICATION" -> "CHANGE_CONTROL".equals(type) ? "QA verification" : "HOD verification";
            case "PENDING_VERIFICATION_REVIEW" -> "QA verification review";
            default -> status.replace('_', ' ').toLowerCase();
        };
    }

    private String recordLabel(String type, Object id) {
        String table = Arrays.stream(MODULES).filter(m -> m[0].equals(type)).map(m -> m[1]).findFirst().orElse(null);
        if (table == null || id == null) return type;
        @SuppressWarnings("unchecked")
        List<Object> n = em.createNativeQuery("SELECT record_number FROM " + table + " WHERE id = :id")
                .setParameter("id", ((Number) id).longValue()).getResultList();
        return n.isEmpty() ? type : (String) n.get(0);
    }

    private static LocalDate toDate(Object o) {
        if (o == null) return null;
        if (o instanceof Date d) return d.toLocalDate();
        if (o instanceof Timestamp t) return t.toLocalDateTime().toLocalDate();
        if (o instanceof java.time.LocalDate l) return l;
        if (o instanceof java.time.LocalDateTime l) return l.toLocalDate();
        if (o instanceof java.time.Instant i) return i.atZone(java.time.ZoneId.systemDefault()).toLocalDate();
        if (o instanceof java.time.OffsetDateTime odt) return odt.toLocalDate();
        if (o instanceof BigDecimal) return null;
        return LocalDate.parse(o.toString().substring(0, 10));
    }

    private static String nz(String s) { return s == null ? "" : s; }

    private static String stripHtml(String s) {
        String t = s.replaceAll("<[^>]*>", " ").replace("&nbsp;", " ").replaceAll("\\s+", " ").trim();
        return t.length() > 120 ? t.substring(0, 117) + "…" : t;
    }

    private static String fullName(User u) {
        String n = (nz(u.getFirstName()) + " " + nz(u.getLastName())).trim();
        return n.isEmpty() ? u.getUsername() : n;
    }
}
