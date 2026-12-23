package com.qms.module.qms.common.workflow;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.admin.workflow.entity.WorkflowDefinition;
import com.qms.module.admin.workflow.entity.WorkflowFieldRule;
import com.qms.module.admin.workflow.repository.*;
import com.qms.module.admin.workflow.service.WorkflowDesignerService;
import com.qms.module.admin.workflow.service.WorkflowDesignerService.FieldSetting;
import com.qms.module.admin.workflow.service.WorkflowDesignerService.StageField;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.changecontrol.entity.ChangeControl;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.complaint.entity.MarketComplaint;
import com.qms.module.qms.deviation.entity.Deviation;
import com.qms.module.qms.incident.entity.Incident;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanWrapperImpl;

import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StageFormFieldsTest {

    private final WorkflowDefinitionRepository defs = mock(WorkflowDefinitionRepository.class);
    private final WorkflowFieldRuleRepository rules = mock(WorkflowFieldRuleRepository.class);
    private final WorkflowDesignerService service =
            new WorkflowDesignerService(defs, mock(WorkflowTransitionRepository.class), rules, null, null);

    private static final Map<QmsRecordType, QmsRecord> RECORDS = Map.of(
            QmsRecordType.CAPA, new Capa(), QmsRecordType.DEVIATION, new Deviation(),
            QmsRecordType.INCIDENT, new Incident(), QmsRecordType.MARKET_COMPLAINT, new MarketComplaint(),
            QmsRecordType.CHANGE_CONTROL, new ChangeControl());

    @Test
    void everyFieldExistsOnItsRecordAndSwitchesAreYesNo() {
        List<String> wrong = new ArrayList<>();
        RECORDS.forEach((type, record) -> {
            BeanWrapperImpl bean = new BeanWrapperImpl(record);
            for (QmsStatus s : StageFormFields.statuses(type)) {
                for (var f : StageFormFields.of(type, s)) {
                    String at = type + " " + s + " " + f.key();
                    boolean exists = bean.isReadableProperty(f.key());
                    if (!exists && !f.locked()) wrong.add(at + " does not exist");
                    if (exists && f.kind() == StageFormFields.Kind.SWITCH
                            && bean.getPropertyType(f.key()) != Boolean.class) wrong.add(at + " is not yes/no");
                    if (f.dependsOn() != null && !bean.isReadableProperty(f.dependsOn())) wrong.add(at + " depends on nothing");
                }
            }
        });
        assertThat(wrong).isEmpty();
    }

    private void draft(boolean active) {
        when(defs.findByIdAndIsDeletedFalse(5L)).thenReturn(Optional.of(
                WorkflowDefinition.builder().recordType("DEVIATION").version(1).name("x").active(active).build()));
        when(rules.findByDefinitionIdAndStatusAndFieldKey(any(), any(), any())).thenReturn(Optional.empty());
        when(rules.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void onlyNonMandatoryFieldsOfADraftCanChange() {
        draft(false);
        assertThat(service.saveField(5L, new FieldSetting("PENDING_SITE_HEAD", "comments", true, true)).isRequired()).isTrue();
        assertThatThrownBy(() -> service.saveField(5L, new FieldSetting("PENDING_HOD", "riskAssessment", false, false)))
                .isInstanceOf(AppException.class).hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> service.saveField(5L, new FieldSetting("PENDING_HOD", "capaRequired", true, true)))
                .hasMessageContaining("yes/no");
        assertThatThrownBy(() -> service.saveField(5L, new FieldSetting("PENDING_SITE_HEAD", "comments", false, true)))
                .hasMessageContaining("hidden");
        assertThatThrownBy(() -> service.saveField(5L, new FieldSetting("PENDING_HOD", "nope", true, false)))
                .hasMessageContaining("no such field");
        draft(true);
        assertThatThrownBy(() -> service.saveField(5L, new FieldSetting("PENDING_SITE_HEAD", "comments", true, true)))
                .hasMessageContaining("active");
    }

    @Test
    void hidingASwitchHidesTheFieldThatBelongsToIt() {
        when(rules.findAllByDefinitionIdAndStatus(5L, "PENDING_HOD")).thenReturn(List.of(
                WorkflowFieldRule.builder().fieldKey("capaRequired").visible(false).build(),
                WorkflowFieldRule.builder().fieldKey("linkedCapaNumber").visible(true).required(true).build()));
        StageField linked = service.stageFields(5L, QmsRecordType.DEVIATION, QmsStatus.PENDING_HOD).stream()
                .filter(f -> f.key().equals("linkedCapaNumber")).findFirst().orElseThrow();
        assertThat(linked.visible()).isFalse();
        assertThat(linked.required()).isFalse();
    }

    @Test
    void aRequiredFieldBlocksForwardOnly() {
        Deviation d = new Deviation();
        List<StageField> linked = List.of(new StageField("linkedCapaNumber", "Linked CAPA #", false, true,
                "capaRequired", true, true));
        d.setCapaRequired(false);
        StageRequiredFields.checkExtra(d, linked, QmsStatus.PENDING_QA_REVIEW, false);
        d.setCapaRequired(true);
        assertThatThrownBy(() -> StageRequiredFields.checkExtra(d, linked, QmsStatus.PENDING_QA_REVIEW, false))
                .hasMessageContaining("Linked CAPA #");
        StageRequiredFields.checkExtra(d, linked, QmsStatus.REJECTED, false);
        StageRequiredFields.checkExtra(d, linked, QmsStatus.PENDING_REVIEW, true);
        d.setLinkedCapaNumber("CAPA-1");
        StageRequiredFields.checkExtra(d, linked, QmsStatus.PENDING_QA_REVIEW, false);
    }
}
