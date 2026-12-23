package com.qms.module.qms.common.workflow;

import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.access.QmsStageRules;
import com.qms.common.enums.QmsStatus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.qms.common.enums.QmsStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

class SendBackStagesTest {

    private static List<StatusHistoryEntry> path(QmsStatus... stages) {
        List<StatusHistoryEntry> h = new ArrayList<>();
        for (int i = 1; i < stages.length; i++) {
            h.add(StatusHistoryEntry.of(stages[i - 1], stages[i], "u", null, "c"));
        }
        return h;
    }

    @Test
    void listsEveryStageBehindTheCurrentOne() {
        var h = path(DRAFT, PENDING_REVIEW, PENDING_HOD, PENDING_QA_REVIEW, PENDING_HEAD_QA);
        assertThat(QmsWorkflowEngine.earlierStages(h, PENDING_HEAD_QA))
                .containsExactly(DRAFT, PENDING_REVIEW, PENDING_HOD, PENDING_QA_REVIEW);
    }

    @Test
    void aRecordSentBackCannotJumpAheadToStagesItLeft() {
        var h = path(DRAFT, PENDING_REVIEW, PENDING_HOD, PENDING_QA_REVIEW, PENDING_HEAD_QA, PENDING_HOD);
        assertThat(QmsWorkflowEngine.earlierStages(h, PENDING_HOD)).containsExactly(DRAFT, PENDING_REVIEW);
    }

    @Test
    void aRejectedOrReopenedRecordOnlyReturnsToItsRaiser() {
        assertThat(QmsWorkflowEngine.earlierStages(path(DRAFT, PENDING_REVIEW, PENDING_HOD, REJECTED), REJECTED))
                .containsExactly(DRAFT);
        assertThat(QmsWorkflowEngine.earlierStages(path(DRAFT, PENDING_HEAD_QA, CLOSED), CLOSED))
                .containsExactly(DRAFT);
    }

    @Test
    void reassigningDoesNotChangeTheStages() {
        var h = path(DRAFT, PENDING_REVIEW, PENDING_HOD, PENDING_HOD);
        assertThat(QmsWorkflowEngine.earlierStages(h, PENDING_HOD)).containsExactly(DRAFT, PENDING_REVIEW);
    }

    @Test
    void onlyQaSendsBackFromDepartmentAttachments() {
        assertThat(QmsStageRules.holders(QmsRecordType.CAPA, PENDING_ATTACHMENTS))
                .containsExactly(QmsAction.QA_COMPLETE_ATTACHMENTS);
    }
}
