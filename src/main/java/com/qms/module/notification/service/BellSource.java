package com.qms.module.notification.service;

import com.qms.module.notification.dto.NotificationItem;
import com.qms.module.user.entity.User;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** What one product puts on a person's bell. The bell asks the products this installation has. */
public interface BellSource {

    /** Who is looking, worked out once for all products. */
    record Reader(User user, Set<String> roles, boolean qaHead, boolean siteHead, boolean qaReviewer, boolean ra, LocalDate today) {
        public Long id() { return user.getId(); }
        public boolean has(String role) { return roles.contains(role); }
        /** Old single roles count too, for people from before the org structure. */
        public boolean manager()   { return has("SUPER_ADMIN") || has("QA_MANAGER") || qaHead || siteHead; }
        public boolean qaOfficer() { return has("QA_OFFICER") || qaReviewer; }
        public boolean auditor()   { return has("AUDITOR") || ra; }
    }

    List<NotificationItem> items(Reader reader);
}
