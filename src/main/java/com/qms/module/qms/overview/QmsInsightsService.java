package com.qms.module.qms.overview;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.access.QmsActor;
import com.qms.module.dashboard.insights.CalendarSource;
import com.qms.module.user.entity.User;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

import static com.qms.module.dashboard.insights.SqlValues.nz;
import static com.qms.module.dashboard.insights.SqlValues.toDate;
import static com.qms.module.dashboard.insights.CalendarSource.event;

/**
 * Quality records on the dashboard: trends and key figures, the working facts
 * per module list, and their dates on the calendar.
 *
 * Read with plain SQL over the five record tables, the department comments and
 * action items, and the CAPA effectiveness checks. A record's deadline is the
 * approved extension date, else its target completion / due date, else creation
 * date + the module's target-completion-days policy (tcd_policies).
 */
@Service
@Order(1)
@RequiredArgsConstructor
public class QmsInsightsService implements CalendarSource {

    private final EntityManager      em;
    private final OrgSecurityService orgSecurity;
    private final QmsAccess          access;

    private static final String[][] MODULES = {
        {"CAPA",             "qms_capa"},
        {"DEVIATION",        "qms_deviation"},
        {"INCIDENT",         "qms_incident"},
        {"MARKET_COMPLAINT", "qms_market_complaint"},
        {"CHANGE_CONTROL",   "qms_change_control"},
    };

    /** Statuses that are no longer "open work". */
    private static final String NOT_OPEN =
        "('CLOSED','CANCELLED','REJECTED','DEVIATION_SPAWNED','EFFECTIVENESS_PENDING','EFFECTIVENESS_REVIEW','EFFECTIVENESS_VERIFIED','EFFECTIVENESS_FAILED')";
    private static final String CLOSED_SET =
        "('CLOSED','EFFECTIVENESS_PENDING','EFFECTIVENESS_REVIEW','EFFECTIVENESS_VERIFIED','EFFECTIVENESS_FAILED')";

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
                || orgSecurity.isUserRa(me) || orgSecurity.isUserSiteHead(me)
                || QmsAction.recordTypes().stream().allMatch(access.me()::seesAll);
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
    public Map<String, Object> insights() { return insights(null, null); }

    @Transactional(readOnly = true)
    public Map<String, Object> insights(String module, String department) {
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
                "EFFECTIVENESS_PENDING", "EFFECTIVENESS_REVIEW", "EFFECTIVENESS_VERIFIED", "EFFECTIVENESS_FAILED");
        Set<String> closedSet = Set.of("CLOSED", "EFFECTIVENESS_PENDING", "EFFECTIVENESS_REVIEW", "EFFECTIVENESS_VERIFIED", "EFFECTIVENESS_FAILED");

        // 12-week raised vs closed trend (weeks start Monday).
        LocalDate firstWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(11);
        long[] raised = new long[12], closed = new long[12];
        Map<String, long[]> raisedByModule = new HashMap<>();
        String onlyDept = department == null || department.isBlank() ? null : department.trim();
        Set<String> deptNames = new TreeSet<>();

        Map<String, long[]> byModule = new LinkedHashMap<>();   // open, overdue, closed
        for (String[] m : MODULES) { byModule.put(m[0], new long[3]); raisedByModule.put(m[0], new long[12]); }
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
            String dept = deptName(r[2]);
            deptNames.add(dept);
            if (onlyDept != null && !onlyDept.equals(dept)) continue;
            LocalDate created = toDate(r[3]);
            LocalDate closedOn = toDate(r[4]);
            LocalDate deadline = toDate(r[5]);
            boolean isOpen = !notOpen.contains(status);
            boolean isClosed = closedSet.contains(status);

            if (created != null && !created.isBefore(firstWeek)) {
                int w = (int) (ChronoUnit.DAYS.between(firstWeek, created) / 7);
                if (w >= 0 && w < 12) { raised[w]++; raisedByModule.get(type)[w]++; }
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
        out.put("departments", deptNames);
        out.put("raisedByModule", raisedByModule);
        if (mod == null) {
            out.put("topCauses", topCauses(s, onlyDept, today));
            out.put("repeatProblems", repeatProblems(s, onlyDept, today));
        }
        return out;
    }

    private boolean sees(QmsRecordType type) {
        QmsActor a = access.me();
        return a.seesAll(type) || a.seesDepartment(type);
    }

    private static String deptName(Object department) {
        return department == null ? "No department" : (String) department;
    }

    /** The root causes the CAPAs of the last 12 months name most often. A CAPA may name several. */
    private List<Map<String, Object>> topCauses(Scope s, String onlyDept, LocalDate today) {
        if (!sees(QmsRecordType.CAPA)) return List.of();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = bound(em.createNativeQuery("""
                SELECT r.department, COALESCE(c.label, k.code)
                  FROM qms_capa r
                 CROSS JOIN LATERAL (SELECT DISTINCT TRIM(x) AS code
                                       FROM unnest(string_to_array(r.root_cause_category_codes, ',')) x) k
                  LEFT JOIN qms_root_cause_category c ON c.code = k.code
                 WHERE r.is_deleted = FALSE AND r.status <> 'CANCELLED' AND k.code <> ''
                   AND r.created_at >= :since AND """ + " " + scopeWhere(s))
                .setParameter("since", today.minusYears(1).atStartOfDay()), s).getResultList();
        Map<String, Long> n = new HashMap<>();
        for (Object[] r : rows) {
            if (onlyDept == null || onlyDept.equals(deptName(r[0]))) n.merge((String) r[1], 1L, Long::sum);
        }
        return most(n, 1);
    }

    /** What came back in the last 12 months: deviations marked as repeats, and complaints on the same product and kind. */
    private List<Map<String, Object>> repeatProblems(Scope s, String onlyDept, LocalDate today) {
        Map<String, Long> n = new HashMap<>();
        if (sees(QmsRecordType.DEVIATION)) {
            @SuppressWarnings("unchecked")
            List<Object[]> dev = bound(em.createNativeQuery("""
                    SELECT r.department, r.repeat_of_deviation_number
                      FROM qms_deviation r
                     WHERE r.is_deleted = FALSE AND r.status <> 'CANCELLED' AND r.is_repeat = TRUE
                       AND r.repeat_of_deviation_number IS NOT NULL AND r.created_at >= :since AND """ + " " + scopeWhere(s))
                    .setParameter("since", today.minusYears(1).atStartOfDay()), s).getResultList();
            for (Object[] r : dev) {
                if (onlyDept == null || onlyDept.equals(deptName(r[0]))) n.merge("Deviation " + r[1], 1L, Long::sum);
            }
            n.replaceAll((k, v) -> v + 1);   // the first one counts too
        }
        if (sees(QmsRecordType.MARKET_COMPLAINT)) {
            Map<String, Long> mc = new HashMap<>();
            @SuppressWarnings("unchecked")
            List<Object[]> rows = bound(em.createNativeQuery("""
                    SELECT r.department, TRIM(r.product_name), r.complaint_category
                      FROM qms_market_complaint r
                     WHERE r.is_deleted = FALSE AND r.status <> 'CANCELLED' AND TRIM(r.product_name) <> ''
                       AND r.created_at >= :since AND """ + " " + scopeWhere(s))
                    .setParameter("since", today.minusYears(1).atStartOfDay()), s).getResultList();
            for (Object[] r : rows) {
                if (onlyDept != null && !onlyDept.equals(deptName(r[0]))) continue;
                String kind = r[2] == null ? "" : " · " + ((String) r[2]).replace('_', ' ').toLowerCase();
                mc.merge("Complaints on " + r[1] + kind, 1L, Long::sum);
            }
            mc.forEach((k, v) -> { if (v > 1) n.put(k, v); });
        }
        return most(n, 2);
    }

    /** The six highest counts, from {@code atLeast} up. */
    private static List<Map<String, Object>> most(Map<String, Long> counts, long atLeast) {
        return counts.entrySet().stream().filter(e -> e.getValue() >= atLeast)
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(6).map(e -> Map.<String, Object>of("label", e.getKey(), "count", e.getValue())).toList();
    }

    // ── Calendar ───────────────────────────────────────────────────────

    /** Open records, department comments, action items and effectiveness checks with a date. */
    @Override
    public List<Map<String, Object>> events(View v) {
        User me = v.me();
        LocalDate today = v.today();
        boolean viewAll = v.viewAll();
        Set<Long> hodOf = v.hodOf();
        boolean deptReviewer = Boolean.TRUE.equals(me.getIsDeptReviewer());
        QmsActor ctx = access.me();
        QmsAccess.OpenWork openWork = access.openWork();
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
            boolean mineToAct = isMyAction(ctx, openWork, type, id, status, dept, raiser, assignee);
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
            boolean mine = v.qaHead() || v.qaReviewer() || me.getId().equals(a[5] == null ? null : ((Number) a[5]).longValue());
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

        // A calendar must not tell more than the lists: only kinds of records the person may open.
        events.removeIf(e -> !ctx.systemAccount() && !ctx.has(QmsRecordType.valueOf((String) e.get("recordType")), QmsAction.VIEW));
        return events;
    }

    // ── Who acts next ──────────────────────────────────────────────────

    /** True when the record's current stage is waiting on this user: they hold the permission for it. */
    private static boolean isMyAction(QmsActor a, QmsAccess.OpenWork open, String type, Long id,
                                      String status, Long dept, Long raiser, Long assignee) {
        QmsRecordType t = QmsRecordType.valueOf(type);
        return !open.restsUntilCheck(t, QmsStatus.valueOf(status), id) && a.isNext(t, QmsStatus.valueOf(status), dept, raiser, assignee, open.commentsOn(t, id), open.filesOn(t, id), open.workersOn(t, id));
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
        QmsActor a = access.me();
        QmsAccess.OpenWork openWork = access.openWork();
        LocalDate today = LocalDate.now();
        Set<String> notOpen = Set.of("CLOSED", "CANCELLED", "REJECTED", "DEVIATION_SPAWNED",
                "EFFECTIVENESS_PENDING", "EFFECTIVENESS_REVIEW", "EFFECTIVENESS_VERIFIED", "EFFECTIVENESS_FAILED");

        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(
                "SELECT r.id, r.status, r.department_id, r.raised_by_id, r.created_at, r.closed_date, r.deadline, r.assigned_to_id FROM "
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
            Long assignee = r[7] == null ? null : ((Number) r[7]).longValue();
            // Effectiveness checks come after the record is done, but somebody still has to do them.
            boolean checking = status.equals("EFFECTIVENESS_PENDING") || status.equals("EFFECTIVENESS_REVIEW");
            boolean myAction = (open || checking) && isMyAction(a, openWork, mod, id, status, dept, raiser, assignee);
            boolean byMe = a.id() != null && a.id().equals(raiser);
            boolean late = open && deadline != null && deadline.isBefore(today);
            LocalDate end = open || closedOn == null ? today : closedOn;

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("deadline", deadline == null ? null : deadline.toString());
            m.put("overdue", late);
            m.put("daysLeft", open && deadline != null ? ChronoUnit.DAYS.between(today, deadline) : null);
            m.put("ageDays", created == null ? null : ChronoUnit.DAYS.between(created, end));
            m.put("open", open);
            m.put("waitingOn", open || (checking && !openWork.restsUntilCheck(QmsRecordType.valueOf(mod), QmsStatus.valueOf(status), id)) ? waitingOn(mod, status) : null);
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

    private jakarta.persistence.Query bound(jakarta.persistence.Query q, Scope s) { bindScope(q, s); return q; }

    private static String waitingOn(String type, String status) {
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
            case "PENDING_CLOSURE" -> "Closure by the initiator";
            case "PENDING_CLOSURE_HOD" -> "HOD closure";
            case "PENDING_FINAL_CLOSURE" -> "Final closure";
            case "EFFECTIVENESS_PENDING" -> "effectiveness check";
            case "EFFECTIVENESS_REVIEW" -> "QA review of the check";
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

    private static String stripHtml(String s) {
        String t = s.replaceAll("<[^>]*>", " ").replace("&nbsp;", " ").replaceAll("\\s+", " ").trim();
        return t.length() > 120 ? t.substring(0, 117) + "…" : t;
    }

    private static String fullName(User u) {
        String n = (nz(u.getFirstName()) + " " + nz(u.getLastName())).trim();
        return n.isEmpty() ? u.getUsername() : n;
    }
}
