package com.qms.module.qms.common.dto.response;

import com.qms.module.qms.common.entity.QmsTcdExtensionHistory;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@Builder
public class TcdExtensionHistoryResponse {
    private Long          id;
    /** P1 · Batch-2 — EXT-###### display number derived from id. */
    private String        recordNumber;
    private LocalDate     previousTargetDate;
    private LocalDate     requestedDate;
    private String        reasonCode;
    private String        reasonText;
    private String        status;
    private Long          requestedById;
    private LocalDateTime requestedAt;
    private Long          decidedById;
    private LocalDateTime decidedAt;
    private String        decisionRemark;
    // Phase 4 Stage 7G — approval ladder.
    private Integer       approvalLevel;
    private String        requiredApproverTier;

    public static TcdExtensionHistoryResponse from(QmsTcdExtensionHistory h) {
        return TcdExtensionHistoryResponse.builder()
                .id(h.getId())
                // P1 · Batch-2 — harmonised EXT-###### display number.
                .recordNumber(h.getId() == null ? null : String.format("EXT-%06d", h.getId()))
                .previousTargetDate(h.getPreviousTargetDate())
                .requestedDate(h.getRequestedDate())
                .reasonCode(h.getReasonCode())
                .reasonText(h.getReasonText())
                .status(h.getStatus())
                .requestedById(h.getRequestedById())
                .requestedAt(h.getRequestedAt())
                .decidedById(h.getDecidedById())
                .decidedAt(h.getDecidedAt())
                .decisionRemark(h.getDecisionRemark())
                .approvalLevel(h.getApprovalLevel())
                .requiredApproverTier(h.getRequiredApproverTier())
                .build();
    }
}
