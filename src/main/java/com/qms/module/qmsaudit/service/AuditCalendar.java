package com.qms.module.qmsaudit.service;

import com.qms.module.dashboard.insights.CalendarSource;
import com.qms.module.user.entity.User;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.qms.module.dashboard.insights.SqlValues.nz;
import static com.qms.module.dashboard.insights.SqlValues.toDate;
import static com.qms.module.dashboard.insights.CalendarSource.event;

/** Planned audits on the calendar: for the lead auditor, QA and the site view. */
@Component
@Order(3)
@RequiredArgsConstructor
public class AuditCalendar implements CalendarSource {

    private final EntityManager em;

    @Override
    public List<Map<String, Object>> events(View v) {
        User me = v.me();
        List<Map<String, Object>> events = new ArrayList<>();
        @SuppressWarnings("unchecked")
        List<Object[]> au = em.createNativeQuery("""
            SELECT a.id, a.record_number, a.title, a.audit_type, a.scheduled_date, a.status, a.lead_auditor_id, a.lead_auditor_name
              FROM qms_audit_schedule a
             WHERE a.is_deleted = FALSE AND a.status IN ('PLANNED','IN_PROGRESS') AND a.scheduled_date IS NOT NULL""")
                .getResultList();
        for (Object[] a : au) {
            boolean lead = a[6] != null && me.getId().equals(((Number) a[6]).longValue());
            if (!lead && !v.viewAll() && !v.qaHead() && !v.qaReviewer()) continue;
            String type = a[3] == null ? "" : ((String) a[3]).replace('_', ' ').toLowerCase();
            Map<String, Object> e = event("AU-" + a[0], toDate(a[4]), "AUDIT",
                    "Audit · " + nz((String) a[2]),
                    (lead ? "You lead this " : "Lead " + nz((String) a[7]) + " · ") + type + " audit"
                            + ("IN_PROGRESS".equals(a[5]) ? " · in progress" : ""),
                    lead, v.today());
            e.put("recordNumber", a[1]);
            e.put("ownerName", a[7]);
            e.put("link", "AUDIT");
            events.add(e);
        }
        @SuppressWarnings("unchecked")
        List<Object[]> open = em.createNativeQuery("""
            SELECT f.id, a.record_number, f.finding_no, f.text, f.due_date, f.owner_name
              FROM qms_audit_finding f JOIN qms_audit_schedule a ON a.id = f.audit_id
             WHERE f.status = 'OPEN' AND a.is_deleted = FALSE AND f.owner_id = :me""")
                .setParameter("me", me.getId()).getResultList();
        for (Object[] f : open) {
            Map<String, Object> e = event("AF-" + f[0], toDate(f[4]), "AUDIT", "Audit finding · " + nz((String) f[3]),
                    "You own finding " + f[2] + " of " + f[1], true, v.today());
            e.put("recordNumber", f[1]);
            e.put("ownerName", f[5]);
            e.put("link", "AUDIT");
            events.add(e);
        }
        return events;
    }
}
