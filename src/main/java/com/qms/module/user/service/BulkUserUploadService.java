package com.qms.module.user.service;

import com.qms.common.exception.AppException;
import com.qms.module.user.dto.request.BulkUserUploadRequest;
import com.qms.module.user.dto.request.CreateUserRequest;
import com.qms.module.user.dto.response.BulkUserUploadResponse;
import com.qms.module.user.dto.response.UserResponse;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Bulk-creates users one row at a time. Each row is checked and saved on its
 * own, so a single bad row is reported and does not stop the rest.
 *
 * No license is auto-assigned on bulk upload — admins must subsequently
 * allocate licenses to control the seat count.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BulkUserUploadService {

    private final UserService userService;
    private final Validator   validator;

    public BulkUserUploadResponse upload(BulkUserUploadRequest req) {
        List<BulkUserUploadResponse.CreatedUserSummary> created = new ArrayList<>();
        List<BulkUserUploadResponse.RowError>           errors  = new ArrayList<>();

        boolean autoGen = Boolean.TRUE.equals(req.getAutoGeneratePasswords());

        for (int i = 0; i < req.getUsers().size(); i++) {
            CreateUserRequest row = req.getUsers().get(i);

            // Auto-generated password fallback (admin convenience).
            if (autoGen && row != null && (row.getPassword() == null || row.getPassword().isBlank())) {
                row.setPassword(defaultPasswordFor(row));
            }

            try {
                String problems = validator.validate(row).stream()
                        .map(v -> v.getMessage()).sorted().collect(Collectors.joining("; "));
                if (!problems.isEmpty()) throw AppException.badRequest(problems);
                UserResponse saved = userService.create(row);
                created.add(BulkUserUploadResponse.CreatedUserSummary.builder()
                        .rowIndex(i)
                        .userId(saved.getId())
                        .username(saved.getUsername())
                        .build());
            } catch (Exception ex) {
                log.warn("Bulk upload row {} failed: {}", i, ex.getMessage());
                errors.add(BulkUserUploadResponse.RowError.builder()
                        .rowIndex(i)
                        .username(row.getUsername())
                        .message(rootCauseMessage(ex))
                        .build());
            }
        }

        return BulkUserUploadResponse.builder()
                .total(req.getUsers().size())
                .created(created.size())
                .failed(errors.size())
                .createdUsers(created)
                .errors(errors)
                .build();
    }

    /**
     * Default password: initials (first letter large), joining year and "@123",
     * e.g. Jkd2024@123. It has a small and a large letter, as every password
     * needs. The user must change it at the first sign-in.
     */
    private String defaultPasswordFor(CreateUserRequest row) {
        String given = row.getInitials() == null ? "" : row.getInitials().trim();
        String base = given.length() < 2 ? given + "usr" : given;
        String initials = base.substring(0, 1).toUpperCase() + base.substring(1).toLowerCase();
        int year = row.getJoiningDate() != null
                ? row.getJoiningDate().getYear()
                : LocalDate.now().getYear();
        return initials + year + "@123";
    }

    private String rootCauseMessage(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null && cur.getCause() != cur) cur = cur.getCause();
        return cur.getMessage() != null ? cur.getMessage() : t.getClass().getSimpleName();
    }
}
