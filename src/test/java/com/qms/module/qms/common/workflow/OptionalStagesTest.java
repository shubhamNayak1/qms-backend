package com.qms.module.qms.common.workflow;

import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.access.QmsStageRules;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.module.qms.changecontrol.entity.ChangeControl;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.deviation.entity.Deviation;
import com.qms.module.qms.incident.entity.Incident;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.qms.common.enums.QmsStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

class OptionalStagesTest {

    private static QmsStatus next(QmsRecordType type, QmsRecord r, QmsStatus from) {
        return OptionalStages.required(r, OptionalStages.after(type, from)).map(OptionalStages.OptionalStage::status).orElse(null);
    }

    @Test
    void everyOptionalStageIsAnAllowedMoveAndARealField() {
        Map<QmsRecordType, QmsRecord> records = Map.of(QmsRecordType.CAPA, new Capa(), QmsRecordType.DEVIATION, new Deviation(),
                QmsRecordType.INCIDENT, new Incident(), QmsRecordType.CHANGE_CONTROL, new ChangeControl());
        records.forEach((type, r) -> {
            for (QmsStatus from : WorkflowTransition.statuses(type)) {
                assertThat(next(type, r, from)).isNull();
                OptionalStages.after(type, from).forEach(s ->
                        assertThat(WorkflowTransition.isAllowed(type, from, s.status())).as(type + " " + from + " " + s).isTrue());
            }
        });
    }

    @Test
    void aDeviationVisitsTheCustomerThenTheSiteHead() {
        Deviation d = new Deviation();
        d.setCustomerCommentRequired(true);
        d.setSiteHeadRequired(true);
        assertThat(next(QmsRecordType.DEVIATION, d, PENDING_RA_REVIEW)).isEqualTo(PENDING_CUSTOMER_COMMENT);
        assertThat(next(QmsRecordType.DEVIATION, d, PENDING_CUSTOMER_COMMENT)).isEqualTo(PENDING_SITE_HEAD);
    }

    @Test
    void aChangeControlCanGoToTheCustomerWithoutTheSiteHead() {
        ChangeControl c = new ChangeControl();
        c.setCustomerCommunicationRequired(true);
        assertThat(next(QmsRecordType.CHANGE_CONTROL, c, PENDING_RA_REVIEW)).isEqualTo(PENDING_CUSTOMER_COMMENT);
        c.setSiteHeadRequired(true);
        assertThat(next(QmsRecordType.CHANGE_CONTROL, c, PENDING_RA_REVIEW)).isEqualTo(PENDING_SITE_HEAD);
        assertThat(next(QmsRecordType.CHANGE_CONTROL, c, PENDING_SITE_HEAD)).isEqualTo(PENDING_CUSTOMER_COMMENT);
    }

    @Test
    void aRequiredStageCannotBeSkippedButOtherMovesStayOpen() {
        var stages = OptionalStages.after(QmsRecordType.CAPA, PENDING_QA_REVIEW);
        var site = stages.get(0);
        assertThat(OptionalStages.skips(stages, site, PENDING_HEAD_QA)).isTrue();
        assertThat(OptionalStages.skips(stages, site, PENDING_SITE_HEAD)).isFalse();
        assertThat(OptionalStages.skips(stages, site, PENDING_DEPT_COMMENT)).isFalse();
        assertThat(OptionalStages.skips(stages, site, DRAFT)).isFalse();
    }

    @Test
    void whoMayUseTheOptionalStages() {
        assertThat(QmsStageRules.forward(QmsRecordType.CAPA, PENDING_QA_REVIEW, PENDING_SITE_HEAD)).isEqualTo(QmsAction.QA_EVALUATION);
        assertThat(QmsStageRules.forward(QmsRecordType.DEVIATION, PENDING_RA_REVIEW, PENDING_SITE_HEAD)).isEqualTo(QmsAction.RA_EVALUATION);
        assertThat(QmsStageRules.forward(QmsRecordType.DEVIATION, PENDING_RA_REVIEW, PENDING_CUSTOMER_COMMENT)).isEqualTo(QmsAction.RA_EVALUATION);
        assertThat(QmsStageRules.forward(QmsRecordType.CAPA, PENDING_SITE_HEAD, PENDING_HEAD_QA)).isEqualTo(QmsAction.SITE_HEAD_APPROVAL);
    }
}
