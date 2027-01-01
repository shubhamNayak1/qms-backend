package com.qms.module.lms.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.enums.TrainingType;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class EnrollmentResponse {

    private Long             id;
    private Long             userId;
    private String           userName;
    private String           userEmail;
    private String           userDepartment;

    private Long             programId;
    private String           programCode;
    private String           programTitle;

    private TrainingType     trainingType;
    private boolean          examEnabled;
    private Integer          maxAttempts;
    private boolean          mandatory;
    /** Done alone, so the trainee starts it; otherwise it starts with the attendance. */
    private boolean          selfPaced;
    /** How many documents, videos and texts the course has. */
    private int              materials;

    private EnrollmentStatus status;
    private LocalDate        dueDate;
    private LocalDateTime    startedAt;
    private LocalDateTime    completedAt;

    private Integer          progressPercent;
    private Integer          attemptsUsed;
    private Integer          lastScore;

    private String           assignedByName;
    private String           assignmentReason;
    private String           waiverReason;
    private String           waivedByName;
    private String           cancelReason;
    private String           cancelledByName;

    // ── Attendance ────────────────────────────────────────────
    private Boolean          attendanceMarked;
    private LocalDate        attendanceDate;

    // ── Compliance ────────────────────────────────────────────
    private LocalDateTime    complianceSubmittedAt;
    private LocalDateTime    complianceReviewedAt;
    private String           complianceReviewedBy;

    // ── Retraining link ───────────────────────────────────────
    private Long             retrainingOfEnrollmentId;
    /** A one-to-one session is still needed before the exam. */
    /** Learned at the workplace; a practical check ends it. */
    private boolean          onTheJob;
    /** Only for on-the-job training: the exam is done, the practical check is still open. */
    private boolean          examPassed;
    private boolean          coachingOpen;
    private LocalDateTime    coachedAt;
    private String           coachedBy;
    private String           coachingNote;

    private boolean          overdue;
    private boolean          compliant;

    private List<ContentProgressSummary> contentProgress;
    private CertificateResponse          certificate;

    private LocalDateTime    createdAt;
    private LocalDateTime    updatedAt;

    @Data @Builder
    public static class ContentProgressSummary {
        private Long    contentId;
        private String  contentTitle;
        private String  contentType;
        private Boolean isCompleted;
        private Boolean acknowledged;
        private Integer viewPercent;
        private Integer displayOrder;
        private Boolean isRequired;
    }
}
