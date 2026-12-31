package com.qms.module.dashboard.insights;

import com.qms.common.exception.AppException;
import com.qms.common.product.Products;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

import static com.qms.module.dashboard.insights.SqlValues.nz;

/** The dashboard's calendar. Works out who is asking; the products supply the dates. */
@Service
@RequiredArgsConstructor
public class DashboardCalendarService {

    private final EntityManager        em;
    private final OrgSecurityService   orgSecurity;
    private final HeadedDepartments    heads;
    private final Products             products;
    private final List<CalendarSource> sources;   // one per product, in display order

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
        User me = orgSecurity.currentUser().orElseThrow(() -> AppException.forbidden("Authentication required."));
        LocalDate today = LocalDate.now();
        boolean qaHead = orgSecurity.isUserQaHead(me);
        boolean qaReviewer = orgSecurity.isUserQaReviewer(me);
        // Site-wide view: admins, the QA head and the site head.
        boolean viewAll = orgSecurity.isSuperAdmin() || qaHead || orgSecurity.isUserSiteHead(me)
                || me.getRoles().stream().anyMatch(r -> Set.of("ADMIN", "SUPER_ADMIN", "QA_HEAD", "SITE_HEAD").contains(r.getName()));
        Set<Long> hodOf = heads.of(me);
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

        CalendarSource.View view = new CalendarSource.View(me, viewAll, hodOf, hodDeptNames, qaHead, qaReviewer, today);
        products.activeParts(sources).forEach(p -> events.addAll(p.events(view)));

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

        // A comment request or action item may have no target date; it has no place on a calendar.
        events.removeIf(e -> e.get("date") == null);
        events.sort(Comparator.comparing((Map<String, Object> e) -> (String) e.get("date")));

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
}
