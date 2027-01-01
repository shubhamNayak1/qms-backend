package com.qms.module.admin.workflow;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.module.admin.workflow.entity.WorkflowDefinition;
import com.qms.module.admin.workflow.entity.WorkflowTransition;
import com.qms.module.admin.workflow.repository.WorkflowTransitionRepository;
import com.qms.module.admin.workflow.service.CurrentWorkflowService;
import com.qms.module.admin.workflow.service.WorkflowDesignerService;
import com.qms.module.qms.common.workflow.WorkflowRuleResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CurrentWorkflowServiceTest {

    private final WorkflowDesignerService designer = mock(WorkflowDesignerService.class);
    private final WorkflowTransitionRepository txRepo = mock(WorkflowTransitionRepository.class);
    private final WorkflowRuleResolver rules = new WorkflowRuleResolver(designer);
    private final com.qms.module.qms.common.workflow.QmsWorkflowEngine engine =
            mock(com.qms.module.qms.common.workflow.QmsWorkflowEngine.class);
    private final com.qms.module.qms.common.access.QmsAccess access = mock(com.qms.module.qms.common.access.QmsAccess.class);
    private final CurrentWorkflowService service = new CurrentWorkflowService(designer, rules, txRepo, engine,
            access, mock(com.qms.module.qms.duty.RecordDuties.class));

    /** Rows of the active version; empty means the built-in flow is live. */
    private final List<WorkflowTransition> active = new ArrayList<>();
    private final List<WorkflowTransition> copied = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(access.rightsOn(any())).thenReturn(new com.qms.module.qms.common.access.QmsAccess.Rights(Set.of(), Set.of()));
        when(designer.transitionsFor(any(), any())).thenAnswer(i -> active.stream()
                .filter(t -> t.getFromStatus().equals(i.getArgument(1)))
                .sorted(Comparator.comparing(WorkflowTransition::getSortOrder)).toList());
        when(designer.createDraft(any())).thenAnswer(i -> i.getArgument(0));
        when(txRepo.saveAll(any())).thenAnswer(i -> {
            Iterable<WorkflowTransition> rows = i.getArgument(0);
            rows.forEach(copied::add);
            return copied;
        });
    }

    @ParameterizedTest
    @EnumSource(value = QmsRecordType.class,
            names = {"CAPA", "DEVIATION", "INCIDENT", "MARKET_COMPLAINT", "CHANGE_CONTROL"})
    void activatingAnUneditedCopyChangesNothing(QmsRecordType type) {
        Map<QmsStatus, Set<QmsStatus>> allowed = new EnumMap<>(QmsStatus.class);
        Map<QmsStatus, Optional<QmsStatus>> approve = new EnumMap<>(QmsStatus.class);
        for (QmsStatus s : QmsStatus.values()) {
            allowed.put(s, Set.copyOf(rules.allowedFrom(type, s)));
            approve.put(s, rules.primaryApprovalTarget(type, s));
        }
        var before = service.current(type.name());

        service.draftFromCurrent(WorkflowDefinition.builder().recordType(type.name()).name("copy").build());
        active.addAll(copied);

        for (QmsStatus s : QmsStatus.values()) {
            assertThat(rules.allowedFrom(type, s)).as("moves from " + s).isEqualTo(allowed.get(s));
            assertThat(rules.primaryApprovalTarget(type, s)).as("approve from " + s).isEqualTo(approve.get(s));
        }
        var after = service.current(type.name());
        assertThat(after.mainPath()).isEqualTo(before.mainPath()).startsWith("DRAFT").endsWith("CLOSED");
        for (int i = 0; i < before.stages().size(); i++) {
            assertThat(after.stages().get(i).moves()).isEqualTo(before.stages().get(i).moves());
        }
    }

    @Test
    void approveNeverFallsThroughToRejectOrCancel() {
        active.add(row("PENDING_HOD", "REJECTED", "Reject", 10));
        active.add(row("PENDING_HOD", "CANCELLED", "Cancel", 20));
        assertThat(rules.primaryApprovalTarget(QmsRecordType.CAPA, QmsStatus.PENDING_HOD)).isEmpty();
    }

    private static WorkflowTransition row(String from, String to, String label, int order) {
        return WorkflowTransition.builder().fromStatus(from).toStatus(to).actionLabel(label).sortOrder(order).build();
    }

    @Test
    void recordScreenFollowsAnEditedFlow() {
        service.draftFromCurrent(WorkflowDefinition.builder().recordType("MARKET_COMPLAINT").name("copy").build());
        active.addAll(copied);
        when(designer.activeFor("MARKET_COMPLAINT")).thenReturn(Optional.of(
                WorkflowDefinition.builder().recordType("MARKET_COMPLAINT").version(3).build()));
        // HOD now goes straight to Head QA; the copied label still names the old step.
        active.stream().filter(t -> t.getFromStatus().equals("PENDING_HOD")
                && t.getToStatus().equals("PENDING_INVESTIGATION")).findFirst().orElseThrow()
                .setToStatus("PENDING_HEAD_QA");

        var record = com.qms.module.qms.complaint.entity.MarketComplaint.builder().build();
        record.setRecordType(QmsRecordType.MARKET_COMPLAINT);
        record.setStatus(QmsStatus.PENDING_HOD);
        var wf = service.forRecord(record);

        assertThat(wf.source()).isEqualTo("CUSTOM");
        assertThat(wf.nextChanged()).isTrue();
        assertThat(wf.route()).extracting(CurrentWorkflowService.RouteStage::status)
                .containsExactly("DRAFT", "PENDING_REVIEW", "PENDING_HOD", "PENDING_HEAD_QA", "CLOSED");
        assertThat(wf.moves().get(0).toStatus()).isEqualTo("PENDING_HEAD_QA");
        assertThat(wf.moves().get(0).label()).isEqualTo("Forward to Head QA approval");
    }

    @Test
    void anAdminsOwnLabelIsKept() {
        active.add(WorkflowTransition.builder().fromStatus("PENDING_HOD").toStatus("PENDING_HEAD_QA")
                .actionLabel("Fast-track to Head QA").sortOrder(1).build());
        var record = com.qms.module.qms.complaint.entity.MarketComplaint.builder().build();
        record.setRecordType(QmsRecordType.MARKET_COMPLAINT);
        record.setStatus(QmsStatus.PENDING_HOD);
        assertThat(service.forRecord(record).moves().get(0).label()).isEqualTo("Fast-track to Head QA");
    }
}
