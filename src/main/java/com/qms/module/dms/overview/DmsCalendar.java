package com.qms.module.dms.overview;

import com.qms.module.dashboard.insights.CalendarSource;
import com.qms.module.user.entity.User;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.qms.module.dashboard.insights.SqlValues.nz;
import static com.qms.module.dashboard.insights.SqlValues.toDate;
import static com.qms.module.dashboard.insights.CalendarSource.event;

/** Periodic reviews on the calendar: the owner's or author's, a department head's department, or all for the site view. */
@Component
@Order(4)
@RequiredArgsConstructor
public class DmsCalendar implements CalendarSource {

    private final EntityManager em;

    @Override
    public List<Map<String, Object>> events(View v) {
        User me = v.me();
        LocalDate today = v.today();
        List<Map<String, Object>> events = new ArrayList<>();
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
            boolean team = d[7] != null && v.hodDeptNames().contains(((String) d[7]).trim().toLowerCase());
            if (!mine && !team && !v.viewAll()) continue;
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
        return events;
    }
}
