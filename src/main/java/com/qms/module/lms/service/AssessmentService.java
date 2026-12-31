package com.qms.module.lms.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.exception.AppException;
import com.qms.module.lms.dto.request.AssessmentAnswerRequest;
import com.qms.module.lms.dto.response.AssessmentAttemptResponse;
import com.qms.module.lms.entity.*;
import com.qms.module.lms.enums.AssessmentStatus;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.enums.QuestionType;
import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.lms.repository.AssessmentAttemptRepository;
import com.qms.module.lms.repository.AssessmentQuestionRepository;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.lms.dto.response.AssessmentQuestionResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AssessmentService {

    private final AssessmentAttemptRepository    attemptRepository;
    private final AssessmentQuestionRepository   questionRepository;
    private final EnrollmentRepository           enrollmentRepository;
    private final EnrollmentService              enrollmentService;
    private final ObjectMapper                   objectMapper;
    private final com.qms.module.org.service.OrgSecurityService orgSecurity;

    // ── Start an attempt ─────────────────────────────────────

    @Audited(action = AuditAction.TRAINING_STARTED, module = AuditModule.TRAINING, entityType = "AssessmentAttempt",
             entityIdArgIndex = 0, description = "Assessment attempt started")
    @Transactional
    public AssessmentAttemptResponse startAttempt(Long enrollmentId) {
        Enrollment enrollment = enrollmentService.findById(enrollmentId);
        Assessment assessment = enrollment.getProgram().getAssessment();

        if (assessment == null) {
            throw AppException.badRequest("This training program has no assessment");
        }
        if (enrollment.getStatus() == EnrollmentStatus.COMPLETED
                || enrollment.getStatus() == EnrollmentStatus.CANCELLED
                || enrollment.getStatus() == EnrollmentStatus.WAIVED
                || enrollment.getStatus() == EnrollmentStatus.RETRAINING
                || enrollment.getStatus() == EnrollmentStatus.PENDING_REVIEW
                || enrollment.getStatus() == EnrollmentStatus.PENDING_HR_REVIEW
                || enrollment.getStatus() == EnrollmentStatus.PENDING_QA_APPROVAL) {
            throw AppException.badRequest("Cannot start assessment for a " + enrollment.getStatus() + " enrollment");
        }

        enrollmentService.requireReadyForExam(enrollment);

        // Block if already an active attempt
        attemptRepository.findActiveAttempt(enrollmentId).ifPresent(a -> {
            throw AppException.conflict("An assessment attempt is already in progress. Submit it first.");
        });

        // Check attempt limit
        int maxAttempts = enrollment.getProgram().getMaxAttempts();
        long used = attemptRepository.countByEnrollment_Id(enrollmentId);
        if (used >= maxAttempts) {
            throw AppException.badRequest(
                    "Maximum attempts reached (" + maxAttempts + "). Contact your manager to reset.");
        }

        int nextAttempt = (int) used + 1;
        AssessmentAttempt attempt = AssessmentAttempt.builder()
                .enrollment(enrollment)
                .assessment(assessment)
                .attemptNumber(nextAttempt)
                .status(AssessmentStatus.IN_PROGRESS)
                .startedAt(LocalDateTime.now())
                .totalMarks(assessment.getTotalMarks())
                .build();

        enrollment.setAttemptsUsed(nextAttempt);
        if (enrollment.getStatus() == EnrollmentStatus.ENROLLED
                || enrollment.getStatus() == EnrollmentStatus.ALLOCATED
                || enrollment.getStatus() == EnrollmentStatus.FAILED) {
            enrollment.setStatus(EnrollmentStatus.IN_PROGRESS);
            enrollment.setStartedAt(LocalDateTime.now());
        }
        enrollmentRepository.save(enrollment);

        log.info("Assessment attempt {} started for enrollmentId={}", nextAttempt, enrollmentId);
        return toResponse(attemptRepository.save(attempt));
    }

    // ── Questions for the taker (TM-22 — Phase 4 Stage 8B) ─────
    //
    // Shuffles the question list and, per-question, the option list,
    // per the Assessment.randomiseQuestions / randomiseAnswers flags.
    // Shuffle is deterministic per-attempt — seeded by the attempt id
    // so a page reload yields the same order the taker just saw. The
    // option-shuffle seed also folds in the question id so different
    // questions get different permutations within one attempt.
    //
    // Correct answers are intentionally omitted from the response.

    public List<AssessmentQuestionResponse> getQuestionsForAttempt(Long enrollmentId) {
        AssessmentAttempt attempt = attemptRepository.findActiveAttempt(enrollmentId)
                .orElseThrow(() -> AppException.notFound(
                        "No active assessment attempt for enrollment " + enrollmentId));

        Assessment assessment = attempt.getAssessment();
        List<AssessmentQuestion> questions = new ArrayList<>(
                questionRepository.findByAssessment_IdAndDisabledFalseOrderByDisplayOrderAsc(assessment.getId()));

        long seed = attempt.getId();
        if (Boolean.TRUE.equals(assessment.getRandomiseQuestions())) {
            Collections.shuffle(questions, new Random(seed));
        }

        boolean shuffleAnswers = Boolean.TRUE.equals(assessment.getRandomiseAnswers());
        List<AssessmentQuestionResponse> out = new ArrayList<>(questions.size());
        for (AssessmentQuestion q : questions) {
            List<String> opts = parseOptions(q.getOptions());
            if (shuffleAnswers && opts != null && opts.size() > 1) {
                opts = new ArrayList<>(opts);
                // Per-question seed — distinct permutations per question
                // within the same attempt, still deterministic on reload.
                Collections.shuffle(opts, new Random(seed * 31L + q.getId()));
            }
            out.add(AssessmentQuestionResponse.builder()
                    .id(q.getId())
                    .questionType(q.getQuestionType())
                    .questionText(q.getQuestionText())
                    .options(opts)
                    .explanation(null) // hidden until submission
                    .marks(q.getMarks())
                    .displayOrder(q.getDisplayOrder())
                    .build());
        }
        return out;
    }

    private List<String> parseOptions(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            return List.of(json.split(","));
        }
    }

    // ── Submit answers ────────────────────────────────────────

    @Audited(action = AuditAction.SUBMIT, module = AuditModule.TRAINING, entityType = "AssessmentAttempt",
             entityIdArgIndex = 0, description = "Assessment answers submitted for grading")
    @Transactional
    public AssessmentAttemptResponse submitAttempt(Long enrollmentId, AssessmentAnswerRequest req) {
        Enrollment enrollment = enrollmentService.findById(enrollmentId);
        AssessmentAttempt attempt = attemptRepository.findActiveAttempt(enrollmentId)
                .orElseThrow(() -> AppException.notFound(
                        "No active assessment attempt found for enrollment " + enrollmentId));

        Assessment assessment = attempt.getAssessment();
        boolean hasShortAnswer = assessment.getActiveQuestions().stream()
                .anyMatch(q -> q.getQuestionType() == QuestionType.SHORT_ANSWER);

        // Persist answers JSON
        try {
            attempt.setAnswersJson(objectMapper.writeValueAsString(req.getAnswers()));
        } catch (JsonProcessingException e) {
            log.warn("Could not serialize answers: {}", e.getMessage());
        }

        if (hasShortAnswer) {
            // Requires manual review
            attempt.setStatus(AssessmentStatus.PENDING_REVIEW);
            attempt.setSubmittedAt(LocalDateTime.now());
        } else {
            // Auto-grade
            int rawScore = autoGrade(assessment.getActiveQuestions(), req.getAnswers());
            int total    = assessment.getTotalMarks();
            int percent  = total == 0 ? 0 : (int) Math.round(rawScore * 100.0 / total);
            boolean passed = percent >= assessment.getPassScore();

            attempt.setRawScore(rawScore);
            attempt.setTotalMarks(total);
            attempt.setScorePercent(percent);
            attempt.setPassed(passed);
            attempt.setSubmittedAt(LocalDateTime.now());
            attempt.setStatus(passed ? AssessmentStatus.PASSED : AssessmentStatus.FAILED);

            enrollment.setLastScore(percent);
            enrollmentRepository.save(enrollment);

            if (passed) {
                enrollmentService.completeEnrollment(enrollment, percent);
                log.info("Assessment PASSED: enrollmentId={} score={}%", enrollmentId, percent);
            } else {
                // Check if max attempts exhausted → trigger retraining
                long totalAttempts = attemptRepository.countByEnrollment_Id(enrollmentId);
                if (totalAttempts >= enrollment.getProgram().getMaxAttempts()) {
                    enrollment.setStatus(EnrollmentStatus.RETRAINING);
                    enrollmentRepository.saveAndFlush(enrollment);   // before the new one: only one open training per person and course
                    createRetrainingEnrollment(enrollment);
                    log.info("Max attempts exhausted for enrollmentId={} — retraining created", enrollmentId);
                } else {
                    enrollment.setStatus(EnrollmentStatus.FAILED);
                    enrollmentRepository.save(enrollment);
                    log.info("Assessment FAILED: enrollmentId={} score={}% (pass={}%, attempt={}/{})",
                            enrollmentId, percent, assessment.getPassScore(), totalAttempts,
                            enrollment.getProgram().getMaxAttempts());
                }
            }
        }

        return toResponse(attemptRepository.save(attempt));
    }

    // ── Manual review (SHORT_ANSWER) ─────────────────────────

    @Audited(action = AuditAction.APPROVE, module = AuditModule.TRAINING, entityType = "AssessmentAttempt",
             entityIdArgIndex = 0, description = "Assessment attempt manually reviewed and scored")
    @Transactional
    public AssessmentAttemptResponse reviewAttempt(Long attemptId, int scorePercent, String comments) {
        AssessmentAttempt attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> AppException.notFound("Assessment attempt", attemptId));
        if (attempt.getStatus() != AssessmentStatus.PENDING_REVIEW) {
            throw AppException.badRequest("Attempt is not awaiting review. Status: " + attempt.getStatus());
        }
        if (scorePercent < 0 || scorePercent > 100) {
            throw AppException.badRequest("Score must be between 0 and 100");
        }

        return finishReview(attempt, scorePercent, comments);
    }

    /** An exam that waits to be marked, with every question and what was answered. */
    public record ToMark(Long attemptId, Long enrollmentId, String userName, String userDepartment, String programCode, String programTitle,
                         Integer attemptNumber, LocalDateTime submittedAt, Integer passScore, boolean own, List<MarkedQuestion> questions) {}

    /** {@code points} is set for questions the system marks itself, and empty for written answers. */
    public record MarkedQuestion(Long id, QuestionType type, String text, String answer, String expected, int marks, Integer points) {}

    public List<ToMark> toMark() {
        return attemptRepository.findPendingManualReview().stream().map(a -> {
            Enrollment e = a.getEnrollment();
            Map<Long, String> answers = answersOf(a);
            return new ToMark(a.getId(), e.getId(), e.getUserName(), e.getUserDepartment(), e.getProgram().getCode(), e.getProgram().getTitle(),
                    a.getAttemptNumber(), a.getSubmittedAt(), a.getAssessment().getPassScore(), isTrainee(e),
                    a.getAssessment().getActiveQuestions().stream().map(q -> new MarkedQuestion(q.getId(), q.getQuestionType(), q.getQuestionText(),
                            answers.getOrDefault(q.getId(), ""), q.getCorrectAnswer() != null && !q.getCorrectAnswer().isBlank() ? q.getCorrectAnswer() : q.getExplanation(),
                            marksOf(q), q.getQuestionType() == QuestionType.SHORT_ANSWER ? null : pointsFor(q, answers))).toList());
        }).toList();
    }

    /** Marks the written answers; the other questions keep the points the system gave them. */
    @Audited(action = AuditAction.APPROVE, module = AuditModule.TRAINING, entityType = "AssessmentAttempt",
             entityIdArgIndex = 0, description = "Written exam answers marked")
    @Transactional
    public AssessmentAttemptResponse mark(Long attemptId, Map<Long, Integer> points, String comments) {
        AssessmentAttempt attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> AppException.notFound("Assessment attempt", attemptId));
        if (attempt.getStatus() != AssessmentStatus.PENDING_REVIEW)
            throw AppException.badRequest("This exam is already marked.");
        Map<Long, String> answers = answersOf(attempt);
        int raw = 0, total = 0;
        for (AssessmentQuestion q : attempt.getAssessment().getActiveQuestions()) {
            total += marksOf(q);
            if (q.getQuestionType() != QuestionType.SHORT_ANSWER) { raw += pointsFor(q, answers); continue; }
            Integer given = points == null ? null : points.get(q.getId());
            if (given == null) throw AppException.badRequest("Give points for every written answer.");
            if (given < 0 || given > marksOf(q)) throw AppException.badRequest("Points must be between 0 and " + marksOf(q) + ".");
            raw += given;
        }
        attempt.setRawScore(raw);
        attempt.setTotalMarks(total);
        return finishReview(attempt, total == 0 ? 0 : (int) Math.round(raw * 100.0 / total), comments);
    }

    private static int marksOf(AssessmentQuestion q) { return q.getMarks() != null ? q.getMarks() : 1; }

    private Map<Long, String> answersOf(AssessmentAttempt a) {
        if (a.getAnswersJson() == null || a.getAnswersJson().isBlank()) return Map.of();
        try {
            return objectMapper.readValue(a.getAnswersJson(), new TypeReference<Map<Long, String>>() {});
        } catch (JsonProcessingException e) {
            throw AppException.badRequest("The answers of this exam could not be read.");
        }
    }

    private boolean isTrainee(Enrollment e) {
        return orgSecurity.currentUser().map(u -> u.getId().equals(e.getUserId())).orElse(false);
    }

    private AssessmentAttemptResponse finishReview(AssessmentAttempt attempt, int scorePercent, String comments) {
        Enrollment enrollment = attempt.getEnrollment();
        if (isTrainee(enrollment)) throw AppException.forbidden("This is your own exam, so somebody else must mark it.");
        int passScore = attempt.getAssessment().getPassScore();
        boolean passed = scorePercent >= passScore;

        attempt.setScorePercent(scorePercent);
        attempt.setPassed(passed);
        attempt.setReviewerComments(comments);
        attempt.setReviewedAt(LocalDateTime.now());
        attempt.setReviewedBy(currentUsername());
        attempt.setStatus(passed ? AssessmentStatus.PASSED : AssessmentStatus.FAILED);

        enrollment.setLastScore(scorePercent);
        if (passed) {
            enrollmentService.completeEnrollment(enrollment, scorePercent);
        } else {
            long totalAttempts = attemptRepository.countByEnrollment_Id(enrollment.getId());
            if (totalAttempts >= enrollment.getProgram().getMaxAttempts()) {
                enrollment.setStatus(EnrollmentStatus.RETRAINING);
                enrollmentRepository.saveAndFlush(enrollment);   // before the new one: only one open training per person and course
                createRetrainingEnrollment(enrollment);
            } else {
                enrollment.setStatus(EnrollmentStatus.FAILED);
                enrollmentRepository.save(enrollment);
            }
        }
        return toResponse(attemptRepository.save(attempt));
    }

    public List<AssessmentAttemptResponse> getPendingReviews() {
        return attemptRepository.findPendingManualReview()
                .stream().map(this::toResponse).toList();
    }

    public List<AssessmentAttemptResponse> getAttemptsByEnrollment(Long enrollmentId) {
        return attemptRepository.findByEnrollment_IdOrderByAttemptNumberDesc(enrollmentId)
                .stream().map(this::toResponse).toList();
    }

    // ── Retraining creation ───────────────────────────────────

    private void createRetrainingEnrollment(Enrollment failed) {
        Enrollment retraining = Enrollment.builder()
                .userId(failed.getUserId())
                .userName(failed.getUserName())
                .userEmail(failed.getUserEmail())
                .userDepartment(failed.getUserDepartment())
                .program(failed.getProgram())
                .status(EnrollmentStatus.ALLOCATED)
                .retrainingOfEnrollmentId(failed.getId())
                .assignedByName("SYSTEM")
                .assignmentReason("Auto-retraining: exam max attempts exhausted")
                .dueDate(failed.getProgram().getCompletionDeadlineDays() != null
                        ? LocalDate.now().plusDays(failed.getProgram().getCompletionDeadlineDays())
                        : null)
                .progressPercent(0)
                .attemptsUsed(0)
                .build();
        enrollmentRepository.save(retraining);
    }

    // ── Auto-grading ──────────────────────────────────────────

    private int autoGrade(List<AssessmentQuestion> questions, Map<Long, String> answers) {
        int score = 0;
        for (AssessmentQuestion q : questions) score += pointsFor(q, answers);
        return score;
    }

    private int pointsFor(AssessmentQuestion q, Map<Long, String> answers) {
        if (q.getQuestionType() == QuestionType.SHORT_ANSWER) return 0;
        String userAnswer   = answers.getOrDefault(q.getId(), "").trim();
        String correctAnswer = q.getCorrectAnswer() != null ? q.getCorrectAnswer().trim() : "";

        boolean correct = switch (q.getQuestionType()) {
            case MULTIPLE_CHOICE, TRUE_FALSE ->
                userAnswer.equalsIgnoreCase(correctAnswer);
            case MULTI_SELECT -> {
                Set<String> userSet    = normalizeSet(userAnswer);
                Set<String> correctSet = normalizeSet(correctAnswer);
                yield userSet.equals(correctSet);
            }
            default -> false;
        };
        return correct ? marksOf(q) : 0;
    }

    private Set<String> normalizeSet(String csv) {
        if (csv == null || csv.isBlank()) return Collections.emptySet();
        Set<String> result = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String s : csv.split(",")) result.add(s.trim());
        return result;
    }

    private String currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "SYSTEM";
    }

    AssessmentAttemptResponse toResponse(AssessmentAttempt a) {
        return AssessmentAttemptResponse.builder()
                .id(a.getId())
                .enrollmentId(a.getEnrollment() != null ? a.getEnrollment().getId() : null)
                .attemptNumber(a.getAttemptNumber())
                .status(a.getStatus())
                .rawScore(a.getRawScore())
                .totalMarks(a.getTotalMarks())
                .scorePercent(a.getScorePercent())
                .passed(a.getPassed())
                .passScore(a.getAssessment() != null ? a.getAssessment().getPassScore() : null)
                .reviewerComments(a.getReviewerComments())
                .startedAt(a.getStartedAt()).submittedAt(a.getSubmittedAt())
                .reviewedAt(a.getReviewedAt()).reviewedBy(a.getReviewedBy())
                .build();
    }
}
