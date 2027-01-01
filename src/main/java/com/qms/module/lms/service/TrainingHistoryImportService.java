package com.qms.module.lms.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.lms.dto.request.TrainingHistoryImportRequest;
import com.qms.module.lms.dto.response.TrainingHistoryImportResponse;
import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.entity.TrainingProgram;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.lms.repository.TrainingProgramRepository;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Phase 4 Stage 8E (TM-35) — DOJ training-history import.
 *
 * Creates backdated COMPLETED enrollments from paper / legacy
 * training records. Each record has an audit tag so the batch can be
 * identified end-to-end; records are tagged {@code is_backdated=true}
 * so the overdue / refresher schedulers skip them.
 *
 * Skipped (not an error):
 *  - duplicate (user, program) — a live or completed enrollment
 *    already exists.
 *  - unknown program code — recorded in errors.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TrainingHistoryImportService {

    private final UserRepository            userRepository;
    private final TrainingProgramRepository programRepository;
    private final EnrollmentRepository      enrollmentRepository;

    @Audited(action = AuditAction.CREATE, module = AuditModule.TRAINING,
             entityType = "EnrollmentHistoryImport", entityIdArgIndex = 0,
             description = "DOJ training-history batch imported for user")
    @Transactional
    public TrainingHistoryImportResponse importForUser(Long userId,
                                                       TrainingHistoryImportRequest req) {
        User user = userRepository.findByIdAndIsDeletedFalse(userId)
                .orElseThrow(() -> AppException.notFound("User", userId));

        List<String> errors = new ArrayList<>();
        List<Long>   created = new ArrayList<>();
        int skipped = 0;
        String importer = currentUsername();

        for (TrainingHistoryImportRequest.HistoryRecord r : req.getRecords()) {
            TrainingProgram program = programRepository
                    .findByCodeAndIsDeletedFalse(r.getProgramCode())
                    .orElse(null);
            if (program == null) {
                errors.add("Unknown program code: " + r.getProgramCode());
                continue;
            }

            // Skip duplicate — a live or completed enrollment already exists.
            boolean duplicate = enrollmentRepository
                    .findFirstByUserIdAndProgram_IdAndIsDeletedFalseOrderByIdDesc(userId, program.getId())
                    .filter(e -> !e.getStatus().isReplaced())   // cancelled or run out: the earlier one counts
                    .isPresent();
            if (duplicate) {
                skipped++;
                continue;
            }

            LocalDateTime completedAt = r.getCompletedOn().atStartOfDay();
            Enrollment e = Enrollment.builder()
                    .userId(userId)
                    .userName(user.getFullName())
                    .userEmail(user.getEmail())
                    .userDepartment(user.getDepartment())
                    .program(program)
                    .status(EnrollmentStatus.COMPLETED)
                    .startedAt(completedAt)
                    .completedAt(completedAt)
                    .progressPercent(100)
                    .attemptsUsed(r.getScorePercent() != null ? 1 : 0)
                    .lastScore(r.getScorePercent())
                    .assignedByName(importer)
                    .assignmentReason("Earlier training"
                            + (r.getNotes() == null || r.getNotes().isBlank() ? "" : ": " + r.getNotes().trim()))
                    .isBackdated(true)
                    .importedFrom(req.getBatchLabel())
                    .build();
            enrollmentRepository.save(e);
            created.add(e.getId());
        }

        log.info("TM-35 import for userId={} batch={} imported={} skipped={} errors={}",
                userId, req.getBatchLabel(), created.size(), skipped, errors.size());

        return TrainingHistoryImportResponse.builder()
                .userId(userId)
                .userName(user.getFullName())
                .batchLabel(req.getBatchLabel())
                .totalRecords(req.getRecords().size())
                .imported(created.size())
                .skipped(skipped)
                .errors(errors)
                .createdEnrollmentIds(created)
                .build();
    }

    private String currentUsername() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a != null && a.getName() != null ? a.getName() : "SYSTEM";
    }
}
