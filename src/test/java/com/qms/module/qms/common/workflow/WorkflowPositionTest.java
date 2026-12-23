package com.qms.module.qms.common.workflow;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static com.qms.common.enums.QmsStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

class WorkflowPositionTest {

    @ParameterizedTest
    @EnumSource(value = QmsRecordType.class,
            names = {"CAPA", "DEVIATION", "INCIDENT", "MARKET_COMPLAINT", "CHANGE_CONTROL"})
    void everyRejectNeedsTheStageOwnerAndEveryReopenNeedsHeadQa(QmsRecordType type) {
        for (QmsStatus from : WorkflowTransition.statuses(type)) {
            if (WorkflowTransition.isAllowed(type, from, REJECTED)) {
                assertThat(WorkflowPosition.requiredFor(type, from, REJECTED)).as("reject at " + from).isNotNull();
            }
        }
        assertThat(WorkflowPosition.requiredFor(type, CLOSED, DRAFT)).isEqualTo(WorkflowPosition.QA_HEAD);
        assertThat(WorkflowPosition.requiredFor(type, CLOSED, REOPENED)).isEqualTo(WorkflowPosition.QA_HEAD);
        assertThat(WorkflowPosition.requiredFor(type, CANCELLED, DRAFT)).isEqualTo(WorkflowPosition.QA_HEAD);
        assertThat(WorkflowPosition.requiredFor(type, PENDING_HOD, REJECTED)).isEqualTo(WorkflowPosition.HOD_OF_RECORD_DEPT);
    }

    @ParameterizedTest
    @EnumSource(value = QmsRecordType.class,
            names = {"CAPA", "DEVIATION", "INCIDENT", "MARKET_COMPLAINT", "CHANGE_CONTROL"})
    void nothingLeavesHeadQaApprovalWithoutHeadQa(QmsRecordType type) {
        for (QmsStatus to : WorkflowTransition.allowedFrom(type, PENDING_HEAD_QA)) {
            assertThat(WorkflowPosition.requiredFor(type, PENDING_HEAD_QA, to)).as("to " + to)
                    .isEqualTo(WorkflowPosition.QA_HEAD);
        }
    }

    @org.junit.jupiter.api.Test
    void acceptingAnEffectivenessCheckNeedsQa() {
        assertThat(WorkflowPosition.requiredFor(QmsRecordType.CAPA, EFFECTIVENESS_PENDING, EFFECTIVENESS_VERIFIED))
                .isEqualTo(WorkflowPosition.QA_REVIEWER);
        assertThat(WorkflowPosition.requiredFor(QmsRecordType.CAPA, EFFECTIVENESS_REVIEW, EFFECTIVENESS_VERIFIED))
                .isEqualTo(WorkflowPosition.QA_REVIEWER);
    }

    @ParameterizedTest
    @EnumSource(value = QmsRecordType.class,
            names = {"CAPA", "DEVIATION", "INCIDENT", "MARKET_COMPLAINT", "CHANGE_CONTROL"})
    void theBuiltInWorkflowKeepsItsOwnRules(QmsRecordType type) {
        for (QmsStatus from : WorkflowTransition.statuses(type)) {
            for (QmsStatus to : WorkflowTransition.allowedFrom(type, from)) {
                assertThat(WorkflowPosition.requiredFor(type, from, to, WorkflowTransition.primaryApprovalTarget(type, from)))
                        .as(from + " to " + to).isEqualTo(WorkflowPosition.requiredFor(type, from, to));
            }
        }
    }

    @org.junit.jupiter.api.Test
    void aChangedNextStepIsMadeByThePersonAtTheCurrentStep() {
        var qa = java.util.Optional.of(PENDING_QA_REVIEW);
        assertThat(WorkflowPosition.requiredFor(QmsRecordType.CAPA, PENDING_REVIEW, PENDING_QA_REVIEW, qa))
                .isEqualTo(WorkflowPosition.DEPT_REVIEWER_OF_RECORD_DEPT);
        assertThat(WorkflowPosition.requiredFor(QmsRecordType.CAPA, DRAFT, PENDING_HOD, java.util.Optional.of(PENDING_HOD)))
                .isEqualTo(WorkflowPosition.ANY_INITIATOR);
        assertThat(WorkflowPosition.requiredFor(QmsRecordType.CAPA, PENDING_QA_REVIEW, PENDING_SITE_HEAD,
                java.util.Optional.of(PENDING_SITE_HEAD))).isEqualTo(WorkflowPosition.QA_REVIEWER);
        // Closing and leaving Head QA approval stay with Head QA in every workflow.
        assertThat(WorkflowPosition.requiredFor(QmsRecordType.CAPA, PENDING_REVIEW, CLOSED, java.util.Optional.of(CLOSED)))
                .isEqualTo(WorkflowPosition.QA_HEAD);
        assertThat(WorkflowPosition.requiredFor(QmsRecordType.CAPA, PENDING_HEAD_QA, PENDING_VERIFICATION,
                java.util.Optional.of(PENDING_VERIFICATION))).isEqualTo(WorkflowPosition.QA_HEAD);
    }
}
