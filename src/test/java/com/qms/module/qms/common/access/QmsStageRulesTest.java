package com.qms.module.qms.common.access;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.module.qms.common.access.QmsStageRules.Move;
import com.qms.module.qms.common.workflow.WorkflowTransition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static com.qms.common.enums.QmsStatus.*;
import static com.qms.module.qms.common.access.QmsAction.*;
import static org.assertj.core.api.Assertions.assertThat;

class QmsStageRulesTest {

    private static final String[] NONE = {};

    @ParameterizedTest
    @EnumSource(value = QmsRecordType.class,
            names = {"CAPA", "DEVIATION", "INCIDENT", "MARKET_COMPLAINT", "CHANGE_CONTROL"})
    void everyMoveInTheWorkflowHasAPermissionThatExists(QmsRecordType type) {
        for (QmsStatus from : WorkflowTransition.statuses(type)) {
            if (from.name().startsWith("PENDING_")) {
                assertThat(QmsStageRules.holders(type, from)).as("who works at " + from).isNotEmpty()
                        .allMatch(a -> a.existsFor(type));
            }
            for (QmsStatus to : WorkflowTransition.allowedFrom(type, from)) {
                Move kind = QmsStageRules.kind(type, from, to, false, WorkflowTransition.primaryApprovalTarget(type, from));
                if (kind == Move.FORWARD) {
                    assertThat(QmsStageRules.forward(type, from, to).existsFor(type)).as(from + " to " + to).isTrue();
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = QmsRecordType.class,
            names = {"CAPA", "DEVIATION", "INCIDENT", "MARKET_COMPLAINT", "CHANGE_CONTROL"})
    void closingAndLeavingHeadQaStayWithHeadQa(QmsRecordType type) {
        for (QmsStatus from : WorkflowTransition.statuses(type)) {
            assertThat(QmsStageRules.forward(type, from, CLOSED)).isEqualTo(HEAD_QA_CLOSURE);
        }
        assertThat(QmsStageRules.forward(type, PENDING_HEAD_QA, PENDING_VERIFICATION))
                .isIn(HEAD_QA_APPROVAL, HEAD_QA_CLOSURE);
        assertThat(QmsStageRules.kind(type, CLOSED, DRAFT, true, Optional.empty())).isEqualTo(Move.REOPEN);
        assertThat(QmsStageRules.kind(type, CLOSED, REOPENED, false, Optional.empty())).isEqualTo(Move.REOPEN);
    }

    @Test
    void thePersonAtTheStageMovesItOnInAnEditedWorkflowToo() {
        assertThat(QmsStageRules.forward(QmsRecordType.CAPA, PENDING_REVIEW, PENDING_QA_REVIEW)).isEqualTo(DEPT_REVIEW);
        assertThat(QmsStageRules.forward(QmsRecordType.CAPA, DRAFT, PENDING_HOD)).isEqualTo(SUBMIT);
        // Going to an "earlier" stage is still a step forward when the workflow makes it the next one.
        assertThat(QmsStageRules.kind(QmsRecordType.CAPA, PENDING_DEPT_COMMENT, PENDING_QA_REVIEW, true,
                Optional.of(PENDING_QA_REVIEW))).isEqualTo(Move.FORWARD);
        assertThat(QmsStageRules.kind(QmsRecordType.CAPA, PENDING_HEAD_QA, PENDING_QA_REVIEW, false,
                Optional.of(PENDING_ATTACHMENTS))).isEqualTo(Move.BACK);
    }

    @Test
    void changeControlAsksTheCustomerAfterTheSiteHead() {
        assertThat(QmsStageRules.kind(QmsRecordType.CHANGE_CONTROL, PENDING_SITE_HEAD, PENDING_CUSTOMER_COMMENT,
                false, Optional.of(PENDING_HEAD_QA))).isEqualTo(Move.FORWARD);
    }

    // ── Who a record waits for ──

    private static QmsActor person(Long id, Long dept, String... permissions) {
        return new QmsActor(id, Set.of(dept), Set.of(), new HashSet<>(Set.of(permissions)), false);
    }

    @Test
    void aDraftWaitsForItsRaiserAndForThePersonItWasGivenTo() {
        QmsActor p = person(1L, 2L, "CAPA_SUBMIT");
        assertThat(p.isNext(QmsRecordType.CAPA, DRAFT, 2L, 9L, 1L, Set.of(), Set.of(), Set.of())).isTrue();
        assertThat(p.isNext(QmsRecordType.CAPA, DRAFT, 2L, 1L, null, Set.of(), Set.of(), Set.of())).isTrue();
        assertThat(p.isNext(QmsRecordType.CAPA, DRAFT, 2L, 9L, 8L, Set.of(), Set.of(), Set.of())).isFalse();
    }

    @Test
    void aRecordWaitsForWhoeverHoldsThePermissionOfItsStage() {
        QmsActor p = person(1L, 2L, "CAPA_DEPT_APPROVAL", "CAPA_QA_EVALUATION");
        assertThat(p.isNext(QmsRecordType.CAPA, PENDING_HOD, 2L, 9L, null, Set.of(), Set.of(), Set.of())).isTrue();
        assertThat(p.isNext(QmsRecordType.CAPA, PENDING_HOD, 3L, 9L, null, Set.of(), Set.of(), Set.of())).as("other department").isFalse();
        assertThat(p.isNext(QmsRecordType.CAPA, PENDING_QA_REVIEW, 3L, 9L, null, Set.of(), Set.of(), Set.of())).isTrue();
        assertThat(p.isNext(QmsRecordType.CAPA, PENDING_QA_REVIEW, 3L, 1L, null, Set.of(), Set.of(), Set.of())).as("own record").isFalse();
        assertThat(p.isNext(QmsRecordType.DEVIATION, PENDING_HOD, 2L, 9L, null, Set.of(), Set.of(), Set.of())).as("other type").isFalse();
        assertThat(person(1L, 2L, NONE).isNext(QmsRecordType.CAPA, PENDING_HOD, 2L, 9L, null, Set.of(), Set.of(), Set.of())).isFalse();
    }

    @Test
    void nobodyReviewsARecordTheyAreResponsibleForOrWorkedOnBeforeATransfer() {
        QmsActor p = person(1L, 2L, "CAPA_QA_EVALUATION", "CAPA_DEPT_APPROVAL");
        assertThat(p.isNext(QmsRecordType.CAPA, PENDING_QA_REVIEW, 3L, 9L, 8L, Set.of(), Set.of(), Set.of())).isTrue();
        assertThat(p.isNext(QmsRecordType.CAPA, PENDING_QA_REVIEW, 3L, 9L, 1L, Set.of(), Set.of(), Set.of())).as("transferred to them").isFalse();
        assertThat(p.isNext(QmsRecordType.CAPA, PENDING_QA_REVIEW, 3L, 9L, 8L, Set.of(), Set.of(), Set.of(1L))).as("worked on it before").isFalse();
        assertThat(p.isNext(QmsRecordType.CAPA, PENDING_HOD, 2L, 9L, 1L, Set.of(), Set.of(), Set.of())).as("a department has one head").isTrue();
    }

    @Test
    void departmentCommentsWaitForTheDepartmentsAndThenForQa() {
        QmsActor head = person(1L, 3L, "CAPA_DEPT_COMMENT");
        QmsActor qa   = person(2L, 7L, "CAPA_QA_COMPLETE_COMMENTS");
        assertThat(head.isNext(QmsRecordType.CAPA, PENDING_DEPT_COMMENT, 2L, 9L, null, Set.of(3L), Set.of(), Set.of())).isTrue();
        assertThat(qa.isNext(QmsRecordType.CAPA, PENDING_DEPT_COMMENT, 2L, 9L, null, Set.of(3L), Set.of(), Set.of())).isFalse();
        assertThat(head.isNext(QmsRecordType.CAPA, PENDING_DEPT_COMMENT, 2L, 9L, null, Set.of(), Set.of(), Set.of())).isFalse();
        assertThat(qa.isNext(QmsRecordType.CAPA, PENDING_DEPT_COMMENT, 2L, 9L, null, Set.of(), Set.of(), Set.of())).isTrue();
    }

    @Test
    void closureWaitsForThePersonWhoRaisedTheRecordOnly() {
        QmsActor p = person(1L, 2L, "CAPA_SUBMIT");
        assertThat(p.isNext(QmsRecordType.CAPA, PENDING_CLOSURE, 2L, 1L, null, Set.of(), Set.of(), Set.of())).isTrue();
        assertThat(p.isNext(QmsRecordType.CAPA, PENDING_CLOSURE, 2L, 9L, null, Set.of(), Set.of(), Set.of())).isFalse();
    }

    @Test
    void aSystemAdministratorSeesEverythingAndActsOnNothing() {
        QmsActor admin = new QmsActor(1L, Set.of(2L), Set.of(2L), Set.of("CAPA_QA_EVALUATION"), true);
        assertThat(admin.seesAll(QmsRecordType.CAPA)).isTrue();
        assertThat(admin.has(QmsRecordType.CAPA, QA_EVALUATION)).isFalse();
        assertThat(admin.isNext(QmsRecordType.CAPA, PENDING_QA_REVIEW, 2L, 9L, null, Set.of(), Set.of(), Set.of())).isFalse();
    }
}
