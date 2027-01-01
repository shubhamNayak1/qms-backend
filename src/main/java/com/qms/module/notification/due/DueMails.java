package com.qms.module.notification.due;

import com.qms.common.util.ZoneIds;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Every morning one mail for each person with all quality dates that are near or past. */
@Slf4j
@Component
@RequiredArgsConstructor
public class DueMails {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    private final List<DueSource>          sources;
    private final EmailNotificationService emails;
    private final com.qms.common.product.Products products;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    @Scheduled(cron = "${qms.notify.due-cron:0 0 7 * * *}", zone = "${app.timezone:Asia/Kolkata}")
    @Transactional
    public void send() {
        LocalDate today = LocalDate.now(ZoneIds.app());
        Map<Long, User> people = new LinkedHashMap<>();
        Map<Long, List<DueSource.Due>> lines = new HashMap<>();
        for (DueSource s : products.activeParts(sources)) {
            for (DueSource.Due d : s.due(today)) {
                for (User u : d.to()) {
                    people.putIfAbsent(u.getId(), u);
                    List<DueSource.Due> mine = lines.computeIfAbsent(u.getId(), k -> new ArrayList<>());
                    if (!mine.contains(d)) mine.add(d);
                }
            }
        }
        people.forEach((id, u) -> {
            List<DueSource.Due> mine = lines.get(id);
            mine.sort(Comparator.comparing(DueSource.Due::due));
            StringBuilder text = new StringBuilder();
            for (DueSource.Due d : mine) text.append("• ").append(d.what()).append(" — ").append(when(d.due(), today)).append('\n');
            emails.notifyUser("QUALITY_DUE", u, Map.of(
                    "headline", mine.size() == 1 ? mine.get(0).what() : mine.size() + " quality tasks are due",
                    "message", "These dates are near or already past:", "details", text.toString().trim(), "deepLink", baseUrl + "/dashboard"));
        });
        if (!people.isEmpty()) log.info("Mails about quality dates: {}", people.size());
    }

    private static String when(LocalDate due, LocalDate today) {
        long late = ChronoUnit.DAYS.between(due, today);
        String day = DAY.format(due);
        if (late == 0) return "due today, " + day;
        long n = Math.abs(late);
        return late > 0 ? "late since " + day + " (" + n + (n == 1 ? " day)" : " days)") : "due " + day + " (in " + n + (n == 1 ? " day)" : " days)");
    }
}
