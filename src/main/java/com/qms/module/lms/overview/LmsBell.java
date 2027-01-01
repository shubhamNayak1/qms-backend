package com.qms.module.lms.overview;

import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.repository.AssessmentAttemptRepository;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.lms.repository.TrainingCertificateRepository;
import com.qms.module.notification.dto.NotificationCategory;
import com.qms.module.notification.dto.NotificationItem;
import com.qms.module.notification.dto.NotificationSeverity;
import com.qms.module.notification.service.BellSource;
import com.qms.module.org.entity.Department;
import com.qms.module.org.repository.DepartmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** Training on the bell: my trainings and certificates, and assessments waiting for a check. */
@Component
@Order(3)
@RequiredArgsConstructor
public class LmsBell implements BellSource {

    private static final int DUE_SOON_DAYS         = 7;
    private static final int CERT_EXPIRY_WARN_DAYS = 30;

    private final EnrollmentRepository          enrollmentRepository;
    private final TrainingCertificateRepository certificateRepository;
    private final AssessmentAttemptRepository   attemptRepository;
    private final DepartmentRepository          departments;
    private final com.qms.module.lms.plan.PracticalCheckService checks;

    @Override
    public List<NotificationItem> items(Reader reader) {
        List<NotificationItem> items = new ArrayList<>();
        Long userId = reader.id();
        LocalDate today = reader.today();

        // Assessments pending manual review (for QA managers / trainers)
        if (reader.manager() || reader.qaOfficer() || reader.auditor()) {
            attemptRepository.findPendingManualReview().forEach(attempt -> {
                Enrollment enr = attempt.getEnrollment();
                items.add(NotificationItem.builder()
                        .id(attempt.getId())
                        .title("Assessment Pending Review: " + enr.getProgram().getTitle())
                        .message(enr.getUserName() + "'s assessment for '"
                                + enr.getProgram().getTitle()
                                + "' requires manual review (submitted: "
                                + (attempt.getSubmittedAt() != null
                                        ? attempt.getSubmittedAt().toLocalDate() : "N/A") + ").")
                        .severity(NotificationSeverity.WARNING)
                        .category(NotificationCategory.LMS)
                        .module("ASSESSMENT_REVIEW")
                        .status("PENDING_REVIEW")
                        .actionRequired("Review the assessment answers and record a pass/fail decision")
                        .link("/lms/assessments/review/" + attempt.getId())
                        .createdAt(attempt.getSubmittedAt())
                        .build());
            });
        }

        // Practical checks, and inductions for HR and QA
        for (var c : checks.waiting()) {
            String what = switch ((String) c.get("kind")) { case "HR" -> "HR Review"; case "QA" -> "QA Approval"; default -> "Practical Check"; };
            items.add(NotificationItem.builder()
                    .id((Long) c.get("enrollmentId"))
                    .title(what + ": " + c.get("programTitle"))
                    .message(c.get("userName") + " has done their part of '" + c.get("programTitle") + "'. It waits for you.")
                    .severity(NotificationSeverity.WARNING)
                    .category(NotificationCategory.LMS)
                    .module("TRAINING_CHECK")
                    .status("PENDING_REVIEW")
                    .actionRequired("Open the training and record your decision")
                    .link("/lms/checks")
                    .build());
        }

        // The head of a department: late trainings of their people, as one item
        List<Long> headed = departments.findAllByHodUserIdAndIsDeletedFalse(userId).stream().map(Department::getId).toList();
        long late = headed.isEmpty() ? 0 : enrollmentRepository.countOverdueIn(headed, userId, today);
        if (late > 0) {
            items.add(NotificationItem.builder()
                    .title("Overdue Training in Your Team")
                    .message(late == 1 ? "1 training of your people is overdue." : late + " trainings of your people are overdue.")
                    .severity(NotificationSeverity.CRITICAL)
                    .category(NotificationCategory.LMS)
                    .module("TEAM_TRAINING")
                    .status("OVERDUE")
                    .overdue(true)
                    .actionRequired("Make sure they finish it")
                    .link("/lms/team")
                    .build());
        }

        LocalDate dueSoonDate = today.plusDays(DUE_SOON_DAYS);
        LocalDate certWarnDate = today.plusDays(CERT_EXPIRY_WARN_DAYS);

        // 1 — Overdue enrollments
        enrollmentRepository.findOverdueForUser(userId, today).forEach(enr -> {
            long daysOverdue = enr.getDueDate().until(today, ChronoUnit.DAYS);
            items.add(NotificationItem.builder()
                    .id(enr.getId())
                    .title("Training Overdue: " + enr.getProgram().getTitle())
                    .message("Your enrollment in '" + enr.getProgram().getTitle()
                            + "' is " + daysOverdue + " day(s) overdue (was due: " + enr.getDueDate() + ").")
                    .severity(NotificationSeverity.CRITICAL)
                    .category(NotificationCategory.LMS)
                    .module("ENROLLMENT")
                    .status(enr.getStatus().name())
                    .dueDate(enr.getDueDate())
                    .overdue(true)
                    .actionRequired("Complete the training immediately to maintain compliance")
                    .link("/lms/enrollments/" + enr.getId())
                    .createdAt(enr.getCreatedAt())
                    .build());
        });

        // 2 — Enrollments due soon (within DUE_SOON_DAYS)
        enrollmentRepository.findDueSoonForUser(userId, today, dueSoonDate).forEach(enr -> {
            long daysLeft = today.until(enr.getDueDate(), ChronoUnit.DAYS);
            items.add(NotificationItem.builder()
                    .id(enr.getId())
                    .title("Training Due Soon: " + enr.getProgram().getTitle())
                    .message("Your enrollment in '" + enr.getProgram().getTitle()
                            + "' is due in " + daysLeft + " day(s) on " + enr.getDueDate() + ".")
                    .severity(NotificationSeverity.WARNING)
                    .category(NotificationCategory.LMS)
                    .module("ENROLLMENT")
                    .status(enr.getStatus().name())
                    .dueDate(enr.getDueDate())
                    .overdue(false)
                    .actionRequired("Complete the training before the due date to avoid non-compliance")
                    .link("/lms/enrollments/" + enr.getId())
                    .createdAt(enr.getCreatedAt())
                    .build());
        });

        // 3 — Training certificates expiring soon
        certificateRepository.findExpiringSoonForUser(userId, today, certWarnDate).forEach(cert -> {
            long daysLeft = today.until(cert.getExpiryDate(), ChronoUnit.DAYS);
            items.add(NotificationItem.builder()
                    .id(cert.getId())
                    .recordNumber(cert.getCertificateNumber())
                    .title("Certificate Expiring: " + cert.getProgramTitle())
                    .message("Your training certificate for '" + cert.getProgramTitle()
                            + "' (Cert# " + cert.getCertificateNumber()
                            + ") expires in " + daysLeft + " day(s) on " + cert.getExpiryDate() + ".")
                    .severity(daysLeft <= 7 ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING)
                    .category(NotificationCategory.LMS)
                    .module("CERTIFICATE")
                    .status("ACTIVE")
                    .dueDate(cert.getExpiryDate())
                    .overdue(false)
                    .actionRequired("Re-enroll and complete the training before the certificate expires")
                    .link("/lms/certificates/" + cert.getId())
                    .createdAt(cert.getIssuedDate() != null ? cert.getIssuedDate().atStartOfDay() : null)
                    .build());
        });

        // 4 — Training certificates that have already expired
        certificateRepository.findExpiredForUser(userId, today).forEach(cert -> {
            items.add(NotificationItem.builder()
                    .id(cert.getId())
                    .recordNumber(cert.getCertificateNumber())
                    .title("Certificate Expired: " + cert.getProgramTitle())
                    .message("Your training certificate for '" + cert.getProgramTitle()
                            + "' expired on " + cert.getExpiryDate()
                            + ". Re-enroll to restore compliance.")
                    .severity(NotificationSeverity.CRITICAL)
                    .category(NotificationCategory.LMS)
                    .module("CERTIFICATE")
                    .status("EXPIRED")
                    .dueDate(cert.getExpiryDate())
                    .overdue(true)
                    .actionRequired("Re-enroll immediately — this certificate has expired")
                    .link("/lms/certificates/" + cert.getId())
                    .createdAt(cert.getIssuedDate() != null ? cert.getIssuedDate().atStartOfDay() : null)
                    .build());
        });

        return items;
    }
}
