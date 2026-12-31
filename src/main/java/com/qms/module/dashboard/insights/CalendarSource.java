package com.qms.module.dashboard.insights;

import com.qms.module.user.entity.User;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The dates one product puts on the calendar. The calendar asks the products this installation has. */
public interface CalendarSource {

    /** Whose calendar it is: {@code viewAll} sees the whole site, a department head the departments in {@code hodOf}. */
    record View(User me, boolean viewAll, Set<Long> hodOf, Set<String> hodDeptNames, boolean qaHead, boolean qaReviewer, LocalDate today) {}

    List<Map<String, Object>> events(View view);

    static Map<String, Object> event(String id, LocalDate date, String kind, String title,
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
}
