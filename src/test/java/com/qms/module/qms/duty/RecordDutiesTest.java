package com.qms.module.qms.duty;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.capa.repository.CapaRepository;
import com.qms.module.qms.changecontrol.entity.ChangeControl;
import com.qms.module.qms.complaint.entity.MarketComplaint;
import com.qms.module.qms.deviation.entity.Deviation;
import com.qms.module.qms.duty.RecordDuties.Key;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RecordDutiesTest {

    private final CapaRepository capas = mock(CapaRepository.class);
    private final RecordDuties duties = new RecordDuties(capas, null, null, null, null, null, null);

    private Deviation deviation(String capa) {
        when(capas.findFirstByParentRecordTypeAndParentRecordIdAndStatusNotAndIsDeletedFalseOrderByIdDesc(any(), any(), any())).thenReturn(Optional.empty());
        Deviation d = new Deviation();
        d.setId(1L);
        d.setRecordType(QmsRecordType.DEVIATION);
        d.setStatus(QmsStatus.PENDING_VERIFICATION_REVIEW);
        d.setCapaRequired(true);
        d.setLinkedCapaNumber(capa);
        return d;
    }

    private void capa(String number, QmsStatus at) {
        Capa c = new Capa();
        c.setRecordNumber(number);
        c.setStatus(at);
        when(capas.findByRecordNumberAndIsDeletedFalse(number)).thenReturn(Optional.of(c));
    }

    @Test
    void aRequiredCapaKeepsTheRecordOpenUntilThereIsOne() {
        assertThatThrownBy(() -> duties.requireDoneForClosing(deviation(null))).isInstanceOf(AppException.class).hasMessageContaining("Raise the CAPA");
        assertThatThrownBy(() -> duties.requireDoneForClosing(deviation("CAPA-9"))).hasMessageContaining("does not exist");
        capa("CAPA-1", QmsStatus.CANCELLED);
        assertThatThrownBy(() -> duties.requireDoneForClosing(deviation("CAPA-1"))).hasMessageContaining("cancelled");
        capa("CAPA-2", QmsStatus.DRAFT);
        assertThatCode(() -> duties.requireDoneForClosing(deviation("CAPA-2"))).doesNotThrowAnyException();
    }

    @Test
    void theSwitchGoesOffOnlyWithAReason() {
        Deviation d = deviation(null);
        assertThatThrownBy(() -> d.takeCapaRequired(false)).isInstanceOf(AppException.class);
        d.takeCapaRequired(null);
        assertThat(d.getCapaRequired()).isTrue();
    }

    @Test
    void noticesOfAChangeAreDueFromItsApproval() {
        ChangeControl c = new ChangeControl();
        c.setId(1L);
        c.setRecordType(QmsRecordType.CHANGE_CONTROL);
        c.setCustomerNotificationRequired(true);
        c.setRegulatoryNotificationRequired(true);
        c.setEffectivenessNeeded(false);
        assertThat(duties.openAt(c, QmsStatus.PENDING_HEAD_QA)).isEmpty();
        assertThat(duties.openAt(c, QmsStatus.PENDING_ATTACHMENTS)).extracting(RecordDuties.Duty::key).containsExactly(Key.CUSTOMER, Key.REGULATORY);
        c.setCustomerNotificationSent(true);
        assertThatThrownBy(() -> duties.requireDoneForClosing(c)).hasMessageContaining("authority").hasMessageNotContaining("customer");
    }

    @Test
    void aTemporaryChangeEndsAfterItsPeriodAlsoWhenTheRecordIsClosed() {
        ChangeControl c = new ChangeControl();
        c.setId(1L);
        c.setRecordType(QmsRecordType.CHANGE_CONTROL);
        c.setEffectivenessNeeded(false);
        c.setChangeCategory("Temporary");
        c.setTemporaryPeriodDays(30);
        c.setImplementationDate(LocalDate.of(2027, 1, 1));
        assertThat(duties.openAt(c, QmsStatus.CLOSED)).singleElement().satisfies(d -> {
            assertThat(d.key()).isEqualTo(Key.TEMPORARY);
            assertThat(d.due()).isEqualTo(LocalDate.of(2027, 1, 31));
        });
        c.setVerificationEffectiveOn(LocalDate.of(2027, 1, 11));
        assertThat(c.temporaryEnd()).isEqualTo(LocalDate.of(2027, 2, 10));
        assertThatCode(() -> duties.requireDoneForClosing(c)).doesNotThrowAnyException();
        c.setTemporaryEndedOn(LocalDate.of(2027, 2, 1));
        assertThat(duties.openAt(c, QmsStatus.CLOSED)).isEmpty();
    }

    @Test
    void aReportableComplaintHasADeadline() {
        MarketComplaint m = new MarketComplaint();
        m.setId(1L);
        m.setRecordType(QmsRecordType.MARKET_COMPLAINT);
        m.setReportableToAuthority(true);
        m.setReceivedDate(LocalDate.of(2027, 1, 1));
        assertThat(duties.openAt(m, QmsStatus.PENDING_HOD)).singleElement().satisfies(d -> assertThat(d.due()).isEqualTo(LocalDate.of(2027, 1, 16)));
        m.setAuthorityReportDue(LocalDate.of(2027, 1, 8));
        assertThat(m.reportDue()).isEqualTo(LocalDate.of(2027, 1, 8));
        assertThatThrownBy(() -> duties.requireDoneForClosing(m)).hasMessageContaining("authority");
        m.setAuthorityReportDate(LocalDate.of(2027, 1, 7));
        assertThat(duties.openAt(m, QmsStatus.PENDING_HEAD_QA)).isEmpty();
    }

    @Test
    void aChangeClosesOnlyAfterTheDecisionOnItsEffectivenessCheck() {
        ChangeControl c = new ChangeControl();
        c.setId(1L);
        c.setRecordType(QmsRecordType.CHANGE_CONTROL);
        assertThatThrownBy(() -> duties.requireDoneForClosing(c)).hasMessageContaining("effectiveness check");
        assertThat(duties.openAt(c, QmsStatus.PENDING_HEAD_QA)).isEmpty();
        assertThat(duties.openAt(c, QmsStatus.CLOSED)).as("closed before this was asked").isEmpty();
        c.setEffectivenessNeeded(true);
        c.setEffectivenessPlanNote("Yield");
        c.setEffectivenessDue(LocalDate.now().plusDays(30));
        assertThatCode(() -> duties.requireDoneForClosing(c)).doesNotThrowAnyException();
        assertThat(duties.openAt(c, QmsStatus.CLOSED)).extracting(RecordDuties.Duty::key).containsExactly(Key.EFFECT_CHECK);
        c.setEffectivenessResult("NOT_EFFECTIVE");
        assertThat(duties.openAt(c, QmsStatus.CLOSED)).extracting(RecordDuties.Duty::key).containsExactly(Key.EFFECT_CAPA);
        capa("CAPA-7", QmsStatus.DRAFT);
        c.setEffectivenessCapaNumber("CAPA-7");
        assertThat(duties.openAt(c, QmsStatus.CLOSED)).isEmpty();
        capa("CAPA-7", QmsStatus.CANCELLED);
        assertThat(duties.openAt(c, QmsStatus.CLOSED)).hasSize(1);
    }
}
