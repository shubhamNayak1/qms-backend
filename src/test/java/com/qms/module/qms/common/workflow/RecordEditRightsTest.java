package com.qms.module.qms.common.workflow;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.org.entity.Department;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.repository.QmsDepartmentAttachmentRepository;
import com.qms.module.qms.common.repository.QmsDepartmentCommentRepository;
import com.qms.module.qms.common.service.QmsRecordGuard;
import com.qms.module.user.delegation.entity.UserDelegation;
import com.qms.module.user.delegation.repository.UserDelegationRepository;
import com.qms.module.user.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Who may change a record's fields and move it on, given only their permissions. */
class RecordEditRightsTest {

    private static final long MINE = 2L, OTHER = 3L;

    private final OrgSecurityService org = mock(OrgSecurityService.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final UserDelegationRepository delegations = mock(UserDelegationRepository.class);
    private final WorkflowRuleResolver rules = mock(WorkflowRuleResolver.class);
    private final com.qms.module.qms.transfer.repository.RecordTransferLineRepository handovers = mock(com.qms.module.qms.transfer.repository.RecordTransferLineRepository.class);
    private final QmsAccess access = new QmsAccess(org, departments,
            mock(QmsDepartmentCommentRepository.class), mock(QmsDepartmentAttachmentRepository.class), delegations,
            mock(com.qms.module.qms.investigation.InvestigationRepository.class), mock(com.qms.module.qms.common.repository.QmsCapaAssessmentRepository.class),
            handovers);
    private final QmsWorkflowEngine engine = new QmsWorkflowEngine(new com.fasterxml.jackson.databind.ObjectMapper(),
            mock(QmsRecordGuard.class), access, null, null, null, null, null, rules, null, null, null, null);

    private final User me = new User();
    private final Capa capa = new Capa();

    @BeforeEach
    void setUp() {
        capa.setRecordType(QmsRecordType.CAPA);
        capa.setDepartmentId(MINE);
        capa.setRaisedById(5L);
        me.setId(9L);
        me.setDepartmentId(MINE);
        when(org.currentUser()).thenReturn(Optional.of(me));
        when(rules.primaryApprovalTarget(any(), any())).thenAnswer(i ->
                WorkflowTransition.primaryApprovalTarget(i.getArgument(0), i.getArgument(1)));
        when(rules.isAllowed(any(), any(), any())).thenAnswer(i ->
                WorkflowTransition.isAllowed(i.getArgument(0), i.getArgument(1), i.getArgument(2)));
        given();
    }

    @AfterEach
    void signOut() { SecurityContextHolder.clearContext(); }

    private void given(String... permissions) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "me", "n/a", AuthorityUtils.createAuthorityList(permissions)));
    }

    private void canEdit(QmsStatus at)    { capa.setStatus(at); assertThatCode(() -> engine.requireCanEdit(capa)).as("" + at).doesNotThrowAnyException(); }
    private void cannotEdit(QmsStatus at) { capa.setStatus(at); assertThatThrownBy(() -> engine.requireCanEdit(capa)).as("" + at).isInstanceOf(AppException.class); }
    private boolean canMove(QmsStatus from, QmsStatus to) { capa.setStatus(from); return engine.canMove(capa, to); }

    @Test
    void withoutAPermissionNothingCanBeEditedEvenByTheDepartmentHead() {
        Department d = new Department();
        d.setId(MINE);
        when(departments.findAllByHodUserIdAndIsDeletedFalse(9L)).thenReturn(List.of(d));
        for (QmsStatus s : WorkflowTransition.statuses(QmsRecordType.CAPA)) cannotEdit(s);
    }

    @Test
    void theRaiserEditsOnlyWhileItIsTheirs() {
        given("CAPA_CREATE");
        capa.setRaisedById(9L);
        canEdit(QmsStatus.DRAFT);
        canEdit(QmsStatus.REJECTED);
        cannotEdit(QmsStatus.PENDING_REVIEW);
        cannotEdit(QmsStatus.PENDING_HOD);
        cannotEdit(QmsStatus.CLOSED);
        given();
        cannotEdit(QmsStatus.DRAFT);
    }

    @Test
    void aDepartmentPermissionWorksAtItsStagesInTheOwnDepartment() {
        given("CAPA_DEPT_APPROVAL", "CAPA_DEPT_VERIFICATION");
        canEdit(QmsStatus.PENDING_HOD);
        canEdit(QmsStatus.PENDING_VERIFICATION);
        cannotEdit(QmsStatus.PENDING_QA_REVIEW);
        cannotEdit(QmsStatus.PENDING_HEAD_QA);
        cannotEdit(QmsStatus.DRAFT);
        capa.setDepartmentId(OTHER);
        cannotEdit(QmsStatus.PENDING_HOD);
    }

    @Test
    void standingInForAnAbsentHeadOpensTheirDepartmentForThatTimeOnly() {
        capa.setDepartmentId(OTHER);
        Department away = new Department();
        away.setId(OTHER);
        when(departments.findAllByHodUserIdAndIsDeletedFalse(7L)).thenReturn(List.of(away));
        UserDelegation cover = UserDelegation.builder().grantorId(7L).delegateId(9L)
                .scope(UserDelegation.Scope.ALL).status(UserDelegation.Status.ACTIVE)
                .startAt(LocalDateTime.now().minusHours(1)).endAt(LocalDateTime.now().plusHours(1)).build();
        when(delegations.findAllByDelegateIdAndIsDeletedFalseOrderByStartAtDesc(9L)).thenReturn(List.of(cover));

        cannotEdit(QmsStatus.PENDING_HOD); // their own permission is still needed
        given("CAPA_DEPT_APPROVAL");
        canEdit(QmsStatus.PENDING_HOD);
        cover.setEndAt(LocalDateTime.now().minusMinutes(1));
        cannotEdit(QmsStatus.PENDING_HOD);
        cover.setEndAt(LocalDateTime.now().plusHours(1));
        cover.setStatus(UserDelegation.Status.REVOKED);
        cannotEdit(QmsStatus.PENDING_HOD);
    }

    @Test
    void theRaiserMayCancelUntilThePeerReviewIsDone() {
        given("CAPA_CREATE");
        capa.setRaisedById(9L);
        assertThat(canMove(QmsStatus.PENDING_REVIEW, QmsStatus.CANCELLED)).isTrue();
        assertThat(canMove(QmsStatus.PENDING_HOD, QmsStatus.CANCELLED)).isFalse();
        capa.setRaisedById(5L);
        assertThat(canMove(QmsStatus.PENDING_REVIEW, QmsStatus.CANCELLED)).isFalse();
    }

    @Test
    void takingOnePermissionAwayStopsOnlyThatAction() {
        given("CAPA_DEPT_APPROVAL", "CAPA_REJECT", "CAPA_SEND_BACK");
        assertThat(canMove(QmsStatus.PENDING_HOD, QmsStatus.PENDING_QA_REVIEW)).isTrue();
        assertThat(canMove(QmsStatus.PENDING_HOD, QmsStatus.REJECTED)).isTrue();
        assertThat(canMove(QmsStatus.PENDING_HOD, QmsStatus.DRAFT)).isTrue();

        given("CAPA_DEPT_APPROVAL");
        assertThat(canMove(QmsStatus.PENDING_HOD, QmsStatus.PENDING_QA_REVIEW)).isTrue();
        assertThat(canMove(QmsStatus.PENDING_HOD, QmsStatus.REJECTED)).isFalse();
        assertThat(canMove(QmsStatus.PENDING_HOD, QmsStatus.DRAFT)).isFalse();

        given("CAPA_REJECT", "CAPA_SEND_BACK");
        assertThat(canMove(QmsStatus.PENDING_HOD, QmsStatus.PENDING_QA_REVIEW)).isFalse();
        assertThat(canMove(QmsStatus.PENDING_HOD, QmsStatus.REJECTED)).as("not at this stage").isFalse();
    }

    @Test
    void nobodyReviewsTheirOwnRecord() {
        given("CAPA_QA_EVALUATION", "CAPA_DEPT_APPROVAL");
        capa.setRaisedById(9L);
        assertThat(canMove(QmsStatus.PENDING_QA_REVIEW, QmsStatus.PENDING_HEAD_QA)).isFalse();
        assertThat(canMove(QmsStatus.PENDING_HOD, QmsStatus.PENDING_QA_REVIEW)).as("a department has one head").isTrue();
    }

    @Test
    void theRefusalNamesThePermission() {
        capa.setStatus(QmsStatus.PENDING_QA_REVIEW);
        assertThatThrownBy(() -> access.requireMove(capa, QmsStatus.PENDING_HEAD_QA,
                com.qms.module.qms.common.access.QmsStageRules.Move.FORWARD))
                .hasMessageContaining("\"QA CAPA Evaluation\"").hasMessageContaining("Admin > Permissions");
    }
}
