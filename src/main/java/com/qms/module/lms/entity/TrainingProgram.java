package com.qms.module.lms.entity;

import com.qms.common.base.BaseEntity;
import com.qms.module.lms.enums.ProgramStatus;
import com.qms.module.lms.enums.TrainingType;
import com.qms.module.lms.enums.TrainingSubType;
import jakarta.persistence.*;
import lombok.*;

import java.util.ArrayList;
import java.util.List;

/**
 * A Training Program is the top-level course definition.
 *
 * Relationships:
 *   ── One Program has many ProgramContent items (ordered content list)
 *   ── One Program has many ProgramDocumentLinks (DMS links)
 *   ── One Program has many Enrollments (user assignments)
 *   ── One Program optionally has one Assessment
 *
 * A program is a TEMPLATE. When a user is assigned, an Enrollment record
 * is created. Progress is tracked on the Enrollment, not the Program.
 *
 * Role Separation:
 *   TRAINING_MANAGER creates/edits Programs.
 *   MANAGER assigns Programs to users (creates Enrollments).
 *   Users consume content via their Enrollments.
 */
@Entity
@Table(
    name = "lms_programs",
    indexes = {
        @Index(name = "idx_prog_status",     columnList = "status"),
        @Index(name = "idx_prog_category",   columnList = "category"),
        @Index(name = "idx_prog_department", columnList = "department"),
        @Index(name = "idx_prog_deleted",    columnList = "is_deleted")
    }
)
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class TrainingProgram extends BaseEntity {

    // ── Identity & classification ────────────────────────────

    @Column(name = "code", nullable = false, unique = true, length = 30)
    private String code;   // e.g. GMP-001, SOP-GOWN-01

    @Column(name = "title", nullable = false, length = 255)
    private String title;

    /** P1 · Batch-9 (TM-13) — free-text qualification criteria per program. */
    @Column(name = "qualification_criteria", columnDefinition = "TEXT")
    private String qualificationCriteria;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "category", length = 100)
    private String category;  // e.g. GMP, Safety, Quality, Technical

    @Column(name = "department", length = 100)
    private String department;

    /** Comma-separated for INDUCTION (multi-department). */
    @Column(name = "departments", length = 1000)
    private String departments;

    @Column(name = "tags", length = 500)
    private String tags;  // comma-separated keywords

    // ── Training type ────────────────────────────────────────

    @Enumerated(EnumType.STRING)
    @Column(name = "training_type", length = 20)
    private TrainingType trainingType;

    @Enumerated(EnumType.STRING)
    @Column(name = "training_sub_type", length = 20)
    private TrainingSubType trainingSubType;

    /** On-the-job training: what the trainee has to show at the practical check, one task per line. */
    @Column(name = "practical_tasks", columnDefinition = "TEXT")
    private String practicalTasks;

    // ── Trainer / coordinator / location ────────────────────

    @Column(name = "trainer_id")
    private Long trainerId;

    @Column(name = "trainer_name", length = 150)
    private String trainerName;

    /** For external / vendor trainers. */
    @Column(name = "vendor_name", length = 150)
    private String vendorName;

    @Column(name = "coordinator_id")
    private Long coordinatorId;

    @Column(name = "coordinator_name", length = 150)
    private String coordinatorName;

    @Column(name = "location", length = 300)
    private String location;

    @Column(name = "conference_link", length = 500)
    private String conferenceLink;

    // ── Exam toggle ──────────────────────────────────────────

    /** Whether an exam/assessment is attached. Controls the exam step in the flow. */
    @Column(name = "exam_enabled", nullable = false)
    @Builder.Default
    private Boolean examEnabled = false;

    // ── Review / rejection ───────────────────────────────────

    @Column(name = "rejection_reason", columnDefinition = "TEXT")
    private String rejectionReason;

    // ── Status & visibility ─────────────────────────────────

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private ProgramStatus status = ProgramStatus.DRAFT;

    @Column(name = "is_mandatory", nullable = false)
    @Builder.Default
    private Boolean isMandatory = false;

    // ── Training config ─────────────────────────────────────

    /** Estimated time to complete in minutes. */
    @Column(name = "estimated_duration_minutes")
    private Integer estimatedDurationMinutes;

    /** Certificate validity in years after completion. Null = no certificate. */
    @Column(name = "certificate_validity_years")
    private Integer certificateValidityYears;

    /**
     * Phase 4 Stage 8C (TM-33) — months between SOP refresher enrollments.
     * When non-null, {@code SopRefresherScheduler} auto-creates a new
     * ALLOCATED enrollment once the user's last COMPLETED enrollment
     * for this program is older than this window. 6 and 12 are the
     * typical pharma cadences (half-yearly / yearly); any positive
     * integer is accepted. Null = no refresher (one-shot programs).
     */
    @Column(name = "refresher_interval_months")
    private Integer refresherIntervalMonths;

    /** Number of days within which a new enrollment must be completed. */
    @Column(name = "completion_deadline_days")
    private Integer completionDeadlineDays;

    /** Whether the assessment must be passed to mark the enrollment COMPLETED. */
    @Column(name = "assessment_required", nullable = false)
    @Builder.Default
    private Boolean assessmentRequired = false;

    /** Pass mark percentage (0–100). Defaults to global lms.assessment.min-pass-score. */
    @Column(name = "pass_score")
    @Builder.Default
    private Integer passScore = 80;

    /** Maximum assessment re-attempts before a manager must reset. */
    @Column(name = "max_attempts")
    @Builder.Default
    private Integer maxAttempts = 3;

    // ── Ownership ───────────────────────────────────────────

    @Column(name = "created_by_name", length = 150)
    private String createdByName;

    /** Who handed it in for review last (user name); neither this person nor the author may approve it. */
    @Column(name = "submitted_by", length = 150)
    private String submittedBy;

    /** Content, exam and settings change only here; after that a revision needs a new review. */
    public boolean isEditable() { return status == ProgramStatus.DRAFT || status == ProgramStatus.REJECTED; }

    public void requireEditable() {
        if (!isEditable())
            throw com.qms.common.exception.AppException.badRequest(status == ProgramStatus.UNDER_REVIEW
                    ? "This program is under review and cannot be changed now."
                    : "This program was approved as it is. Choose \"Revise\" first; the change is then reviewed again.");
    }

    @Column(name = "owner_id")
    private Long ownerId;

    @Column(name = "owner_name", length = 150)
    private String ownerName;

    // ── Relationships ───────────────────────────────────────

    @OneToMany(mappedBy = "program", cascade = CascadeType.ALL,
               orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("displayOrder ASC")
    @Builder.Default
    private List<ProgramContent> contents = new ArrayList<>();

    @OneToMany(mappedBy = "program", cascade = CascadeType.ALL,
               orphanRemoval = true, fetch = FetchType.LAZY)
    @Builder.Default
    private List<ProgramDocumentLink> documentLinks = new ArrayList<>();

    @OneToMany(mappedBy = "program", fetch = FetchType.LAZY)
    @Builder.Default
    private List<Enrollment> enrollments = new ArrayList<>();

    @OneToOne(mappedBy = "program", cascade = CascadeType.ALL,
              orphanRemoval = true, fetch = FetchType.LAZY)
    private Assessment assessment;

    @OneToMany(mappedBy = "program", cascade = CascadeType.ALL,
               orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("sessionDate ASC")
    @Builder.Default
    private List<TrainingSession> sessions = new ArrayList<>();

    // ── Helpers ─────────────────────────────────────────────

    public boolean isPublishable() {
        return !contents.isEmpty() && status == ProgramStatus.DRAFT;
    }

    /** True when program can accept new enrollments. */
    public boolean isEnrollable() {
        return status == ProgramStatus.ACTIVE;
    }

    /** True when program is in a terminal state (no further actions). */
    public boolean isTerminal() {
        return status == ProgramStatus.ARCHIVED || status == ProgramStatus.COMPLETED;
    }
}
