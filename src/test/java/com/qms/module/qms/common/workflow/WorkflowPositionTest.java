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
}
