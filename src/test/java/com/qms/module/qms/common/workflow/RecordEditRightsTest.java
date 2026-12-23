package com.qms.module.qms.common.workflow;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RecordEditRightsTest {

    @Mock OrgSecurityService orgSecurity;
    @Mock com.qms.module.qms.common.service.QmsRecordGuard recordGuard;
    @Mock WorkflowRuleResolver rules;
    @Mock com.qms.module.qms.common.repository.QmsDepartmentCommentRepository deptComments;
    @InjectMocks QmsWorkflowEngine engine;

    private final Capa capa = new Capa();

    @BeforeEach
    void setUp() {
        capa.setRecordType(QmsRecordType.CAPA);
        capa.setDepartmentId(2L);
        capa.setRaisedById(5L);
        User me = new User();
        me.setId(9L);
        when(orgSecurity.currentUser()).thenReturn(Optional.of(me));
        when(rules.primaryApprovalTarget(any(), any())).thenAnswer(i ->
                WorkflowTransition.primaryApprovalTarget(i.getArgument(0), i.getArgument(1)));
        when(rules.isAllowed(any(), any(), any())).thenAnswer(i ->
                WorkflowTransition.isAllowed(i.getArgument(0), i.getArgument(1), i.getArgument(2)));
    }

    private void canEdit(QmsStatus at)    { capa.setStatus(at); assertThatCode(() -> engine.requireCanEdit(capa)).as("" + at).doesNotThrowAnyException(); }
    private void cannotEdit(QmsStatus at) { capa.setStatus(at); assertThatThrownBy(() -> engine.requireCanEdit(capa)).as("" + at).isInstanceOf(AppException.class); }

    @Test
    void someoneWithNoPositionCanEditNothing() {
        for (QmsStatus s : WorkflowTransition.statuses(QmsRecordType.CAPA)) cannotEdit(s);
    }

    @Test
    void theRaiserEditsOnlyWhileItIsTheirs() {
        capa.setRaisedById(9L);
        canEdit(QmsStatus.DRAFT);
        canEdit(QmsStatus.REJECTED);
        cannotEdit(QmsStatus.PENDING_REVIEW);
        cannotEdit(QmsStatus.PENDING_HOD);
        cannotEdit(QmsStatus.CLOSED);
    }

    @Test
    void theHodEditsAtTheirOwnStages() {
        when(orgSecurity.isCurrentUserHodOf(2L)).thenReturn(true);
        canEdit(QmsStatus.PENDING_HOD);
        canEdit(QmsStatus.PENDING_VERIFICATION);
        cannotEdit(QmsStatus.PENDING_QA_REVIEW);
        cannotEdit(QmsStatus.PENDING_HEAD_QA);
        cannotEdit(QmsStatus.DRAFT);
    }
}
