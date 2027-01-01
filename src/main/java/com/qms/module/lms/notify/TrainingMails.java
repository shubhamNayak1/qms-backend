package com.qms.module.lms.notify;

import com.qms.common.util.ZoneIds;
import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.entity.TrainingCertificate;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.lms.repository.TrainingCertificateRepository;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.org.entity.Department;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Mails about training: when it is assigned, 7, 3 and 1 days before it is due, the day after and then
 * weekly while it is late. From the third day on, the head of the person's department hears of it as well.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TrainingMails {

    private static final Set<Long> DAYS_BEFORE = Set.of(7L, 3L, 1L), CERTIFICATE_DAYS = Set.of(30L, 7L);
    private static final int HEAD_HEARS_AFTER = 3;
    /** The trainee has done their part and waits for someone else. */
    private static final Set<EnrollmentStatus> WITH_REVIEWER =
            EnumSet.of(EnrollmentStatus.PENDING_REVIEW, EnrollmentStatus.PENDING_HR_REVIEW, EnrollmentStatus.PENDING_QA_APPROVAL);

    private final EnrollmentRepository          enrollments;
    private final TrainingCertificateRepository certificates;
    private final UserRepository                users;
    private final DepartmentRepository          departments;
    private final EmailNotificationService      emails;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    @Async
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(TrainingAssigned e) {
        try {
            Enrollment t = enrollments.findByIdAndIsDeletedFalse(e.enrollmentId()).orElse(null);
            if (t == null || t.getUserId().equals(t.getAssignedById())) return;   // chosen by the person
            String why = t.getAssignmentReason() == null || t.getAssignmentReason().isBlank() ? "" : " Reason: " + t.getAssignmentReason();
            active(t.getUserId()).ifPresent(u -> emails.notifyUser("TRAINING_ASSIGNED", u, course(t, "A training was assigned to you." + why)));
        } catch (RuntimeException ex) {
            log.warn("Mail about training {} failed: {}", e.enrollmentId(), ex.getMessage());
        }
    }

    /** Tells whoever has to look at a training next. */
    @Async
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(TrainingWaits e) {
        try {
            Enrollment t = enrollments.findByIdAndIsDeletedFalse(e.enrollmentId()).orElse(null);
            if (t == null || !WITH_REVIEWER.contains(t.getStatus())) return;
            String course = t.getProgram().getCode() + " — " + t.getProgram().getTitle();
            Set<User> to = new LinkedHashSet<>();
            String what;
            if (t.getStatus() == EnrollmentStatus.PENDING_REVIEW) {
                what = "Practical check";
                active(t.getUserId()).ifPresent(u -> {
                    headOf(u).ifPresent(to::add);
                    if (u.getReportingManagerId() != null) active(u.getReportingManagerId()).ifPresent(to::add);
                });
                if (t.getProgram().getTrainerId() != null) active(t.getProgram().getTrainerId()).ifPresent(to::add);
                enrollments.findTrainersOf(t.getProgram().getId()).forEach(id -> active(id).ifPresent(to::add));
                if (to.isEmpty()) to.addAll(withRole("TRAINING_MANAGER"));
            } else {
                boolean hr = t.getStatus() == EnrollmentStatus.PENDING_HR_REVIEW;
                what = hr ? "HR review of an induction" : "QA approval of an induction";
                if (hr) to.addAll(withRole("HR"));
                if (to.isEmpty()) {
                    to.addAll(withRole("QA_MANAGER"));
                    for (Department d : departments.findAllByDeptTypeAndIsDeletedFalse(com.qms.module.org.enums.DepartmentType.QA)) if (d.getHodUserId() != null) active(d.getHodUserId()).ifPresent(to::add);
                }
            }
            to.removeIf(u -> u.getId().equals(t.getUserId()));
            for (User u : to) check(u, what + ": " + t.getUserName(), t.getUserName() + " has done their part of this training. It waits for you now.", course, "/lms/checks");
        } catch (RuntimeException ex) {
            log.warn("Mail about the check of training {} failed: {}", e.enrollmentId(), ex.getMessage());
        }
    }

    /** The practical check showed that the person has to practise more. */
    public void practiceNeeded(User trainee, com.qms.module.lms.entity.TrainingProgram p, String by, String remark) {
        check(trainee, "More practice needed: " + p.getTitle(), by + " checked your work. Practise what is written below and then ask for the check again.", remark, "/lms/my");
    }

    private void check(User to, String headline, String message, String details, String path) {
        emails.notifyUser("TRAINING_CHECK", to, Map.of("headline", headline, "message", message, "details", details, "deepLink", baseUrl + path));
    }

    private List<User> withRole(String role) { return users.findActiveWithRole(role); }

    /** Every morning. */
    @Transactional
    public void remind() {
        LocalDate today = LocalDate.now(ZoneIds.app());
        for (Enrollment t : enrollments.findDueSoon(today, today.plusDays(7))) {
            long left = ChronoUnit.DAYS.between(today, t.getDueDate());
            if (!DAYS_BEFORE.contains(left) || WITH_REVIEWER.contains(t.getStatus())) continue;
            Map<String, Object> v = course(t, "Your training is due in " + days(left) + ". Please finish it in time.");
            v.put("headline", "Training due soon");
            active(t.getUserId()).ifPresent(u -> emails.notifyUser("TRAINING_DUE_SOON", u, v));
        }

        Map<User, List<String>> late = new LinkedHashMap<>();
        Map<Long, User> known = new HashMap<>();
        for (Enrollment t : enrollments.findOverdue(today)) {
            if (WITH_REVIEWER.contains(t.getStatus())) continue;
            User u = known.computeIfAbsent(t.getUserId(), id -> active(id).orElse(null));
            if (u == null) continue;
            long days = ChronoUnit.DAYS.between(t.getDueDate(), today);
            String line = t.getProgram().getCode() + " — " + t.getProgram().getTitle() + ", due " + t.getDueDate() + " (" + days(days) + " late)";
            if ((days - 1) % 7 == 0) overdue(u, "Your training is overdue: " + t.getProgram().getTitle(), "Your training is overdue. Please finish it now.", line, "/lms/my");
            if (days >= HEAD_HEARS_AFTER && (days - HEAD_HEARS_AFTER) % 7 == 0) {
                headOf(u).map(h -> known.merge(h.getId(), h, (a, b) -> a)).ifPresent(h -> late.computeIfAbsent(h, x -> new ArrayList<>()).add(u.getFullName() + ": " + line));
            }
        }
        late.forEach((head, lines) -> overdue(head, "Overdue training in your team", "Training of people in your team is overdue. Please make sure they finish it.",
                String.join("\n", lines), "/lms/team"));

        for (TrainingCertificate c : certificates.findExpiringOn(CERTIFICATE_DAYS.stream().map(today::plusDays).toList())) {
            active(c.getUserId()).ifPresent(u -> emails.notifyUser("TRAINING_DUE_SOON", u, new HashMap<>(Map.of(
                    "headline", "Certificate runs out", "courseCode", text(c.getProgramCode()), "courseTitle", text(c.getProgramTitle()), "dueDate", c.getExpiryDate().toString(),
                    "message", "Your certificate " + c.getCertificateNumber() + " runs out on " + c.getExpiryDate() + ". Do the training again before that day.", "deepLink", baseUrl + "/lms/my"))));
        }
    }

    /** The head of the person's department; for a head, or without one, the person they report to. */
    private Optional<User> headOf(User u) {
        Long head = u.getDepartmentId() == null ? null : departments.findByIdAndIsDeletedFalse(u.getDepartmentId()).map(Department::getHodUserId).orElse(null);
        Optional<User> h = head == null || head.equals(u.getId()) ? Optional.empty() : active(head);
        return h.isPresent() || u.getReportingManagerId() == null ? h : active(u.getReportingManagerId());
    }

    private void overdue(User to, String headline, String message, String details, String path) {
        emails.notifyUser("TRAINING_OVERDUE", to, Map.of("headline", headline, "message", message, "details", details, "deepLink", baseUrl + path));
    }

    private Map<String, Object> course(Enrollment t, String message) {
        return new HashMap<>(Map.of("courseCode", text(t.getProgram().getCode()), "courseTitle", text(t.getProgram().getTitle()),
                "dueDate", t.getDueDate() == null ? "—" : t.getDueDate().toString(), "message", message, "deepLink", baseUrl + "/lms/my"));
    }

    private Optional<User> active(Long id) {
        return users.findByIdAndIsDeletedFalse(id).filter(u -> Boolean.TRUE.equals(u.getIsActive()) && !Boolean.TRUE.equals(u.getIsSystem()));
    }

    private static String days(long n) { return n == 1 ? "1 day" : n + " days"; }

    private static String text(String s) { return s == null || s.isBlank() ? "—" : s; }
}
