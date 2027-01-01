package com.qms.module.qms.oos.dto;

import com.qms.common.enums.Priority;
import com.qms.common.enums.QmsStatus;
import com.qms.module.qms.oos.entity.Oos;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@Builder
public class OosResponse {
    private Long       id;
    private String     recordNumber;
    private String     title;
    private String     description;
    private QmsStatus  status;
    private Priority   priority;

    private String     oosPhase;
    private String     oosOutcome;
    private String     outcomeJustification;
    private Long       linkedCapaId;
    /** Null when there is none, or when it was cancelled. */
    private String     linkedCapaNumber;

    private String     productName;
    private String     batchNumber;
    private String     testName;
    private String     testMethod;
    private String     specification;
    private String     observedResult;
    private String     sampleReference;
    private String     analystName;
    private String     limsReference;

    private String     phaseIaNarrative;
    private String     phaseIbNarrative;
    private String     phaseIiNarrative;
    private String     phaseIiiNarrative;

    private Long       raisedById;
    private String     raisedByName;
    private String     assignedToName;
    private String     departmentName;
    private LocalDate  raisedDate;
    private LocalDate  dueDate;
    private LocalDateTime closedAt;

    public static OosResponse from(Oos o) {
        return OosResponse.builder()
                .id(o.getId())
                .recordNumber(o.getRecordNumber())
                .title(o.getTitle())
                .description(o.getDescription())
                .status(o.getStatus())
                .priority(o.getPriority())
                .oosPhase(o.getOosPhase() == null ? null : o.getOosPhase().name())
                .oosOutcome(o.getOosOutcome() == null ? null : o.getOosOutcome().name())
                .outcomeJustification(o.getOutcomeJustification())
                .linkedCapaId(o.getLinkedCapaId())
                .productName(o.getProductName())
                .batchNumber(o.getBatchNumber())
                .testName(o.getTestName())
                .testMethod(o.getTestMethod())
                .specification(o.getSpecification())
                .observedResult(o.getObservedResult())
                .sampleReference(o.getSampleReference())
                .analystName(o.getAnalystName())
                .limsReference(o.getLimsReference())
                .phaseIaNarrative(o.getPhaseIaNarrative())
                .phaseIbNarrative(o.getPhaseIbNarrative())
                .phaseIiNarrative(o.getPhaseIiNarrative())
                .phaseIiiNarrative(o.getPhaseIiiNarrative())
                .raisedById(o.getRaisedById())
                .raisedByName(o.getRaisedByName())
                .assignedToName(o.getAssignedToName())
                .departmentName(o.getDepartmentName())
                .raisedDate(o.getRaisedDate())
                .dueDate(o.getDueDate())
                .closedAt(o.getClosedAt())
                .build();
    }
}
