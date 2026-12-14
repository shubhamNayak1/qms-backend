package com.qms.module.user.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * P1 · Batch-10 — bulk user maintenance payload.
 *
 * Supported actions (case-insensitive):
 *   deactivate       — set isActive=false
 *   activate         — set isActive=true
 *   assignDepartment — move users to {@code department}
 *   assignRole       — give users {@code roleName} (additive, not replace)
 */
@Data
@Schema(description = "Bulk user maintenance request")
public class BulkUserUpdateRequest {

    @NotEmpty
    @Schema(description = "User IDs to act on", example = "[12, 34, 56]")
    private List<Long> userIds;

    @NotNull
    @Schema(description = "Action: deactivate / activate / assignDepartment / assignRole",
            example = "assignDepartment")
    private String action;

    @Schema(description = "Department name — required when action = assignDepartment",
            example = "QA")
    private String department;

    @Schema(description = "Role name — required when action = assignRole",
            example = "QA_REVIEWER")
    private String roleName;
}
