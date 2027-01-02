package com.qms.module.qms.qrm;

import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.service.RecordNumberGenerator;
import com.qms.module.qms.qrm.entity.Risk;
import com.qms.module.qms.qrm.entity.RiskControl;
import com.qms.module.qms.qrm.entity.RiskReview;
import com.qms.module.qms.qrm.repository.RiskControlRepository;
import com.qms.module.qms.qrm.repository.RiskRepository;
import com.qms.module.qms.qrm.repository.RiskReviewRepository;
import com.qms.module.qms.qrm.service.RiskScoring;
import com.qms.module.qms.qrm.service.RiskService;
import com.qms.module.qms.register.RegisterAccess;
import com.qms.module.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Who may accept or close a risk that is or was high, and when. */
class RiskDecisionTest {

    private final RiskRepository risks = mock(RiskRepository.class);
    private final RiskControlRepository measures = mock(RiskControlRepository.class);
    private final RiskReviewRepository reviews = mock(RiskReviewRepository.class);
    private final OrgSecurityService org = mock(OrgSecurityService.class);
    private final RiskService service = new RiskService(mock(RecordNumberGenerator.class), risks, measures, reviews, org,
            mock(RegisterAccess.class), mock(ApplicationEventPublisher.class));
    private final Risk risk = new Risk();

    @BeforeEach
    void setUp() {
        User me = new User();
        me.setId(9L);
        me.setUsername("head.qa");
        when(org.currentUser()).thenReturn(Optional.of(me));
        when(risks.findByIdAndIsDeletedFalse(1L)).thenReturn(Optional.of(risk));
        when(reviews.save(any())).thenAnswer(i -> i.getArgument(0));
        risk.setId(1L);
        risk.setStatus(Risk.Status.OPEN);
        risk.setCreatedBy("hod");
        risk.setScoredById(7L);
        score(80);
    }

    private void score(int rpn) {
        risk.setRpn(rpn);
        risk.setRiskLevel(RiskScoring.bandFor(rpn));
        risk.setPeakRpn(Math.max(rpn, risk.getPeakRpn() == null ? 0 : risk.getPeakRpn()));
    }

    private void measure(RiskControl.Kind kind, Integer after, boolean done, String by) {
        RiskControl c = new RiskControl();
        c.setId(1L);
        c.setKind(kind);
        c.setPostRpn(after);
        c.setCompletedAt(done ? LocalDateTime.now() : null);
        c.setCreatedBy(by);
        when(measures.findAllByRiskIdAndIsDeletedFalseOrderByIdAsc(1L)).thenReturn(List.of(c));
    }

    private void decide(RiskReview.Outcome outcome) {
        RiskReview r = new RiskReview();
        r.setOutcome(outcome);
        r.setNarrative("Looked at it");
        service.postReview(1L, r);
    }

    @Test
    void aHighRiskNeedsAFinishedMeasureWithScores() {
        assertThatThrownBy(() -> decide(RiskReview.Outcome.ACCEPTED)).hasMessageContaining("needs a measure first");
        measure(RiskControl.Kind.EXISTING, 8, true, "hod");
        assertThatThrownBy(() -> decide(RiskReview.Outcome.ACCEPTED)).hasMessageContaining("needs a measure first");
        measure(RiskControl.Kind.IMPLEMENTED, 8, false, "hod");
        assertThatThrownBy(() -> decide(RiskReview.Outcome.ACCEPTED)).hasMessageContaining("needs a measure first");
        measure(RiskControl.Kind.IMPLEMENTED, 8, true, "hod");
        assertThatCode(() -> decide(RiskReview.Outcome.CLOSED)).doesNotThrowAnyException();
    }

    @Test
    void whatIsLeftAfterTheMeasureDecides() {
        measure(RiskControl.Kind.IMPLEMENTED, 64, true, "hod");
        assertThatThrownBy(() -> decide(RiskReview.Outcome.CLOSED)).hasMessageContaining("still high");
        assertThatCode(() -> decide(RiskReview.Outcome.ACCEPTED)).doesNotThrowAnyException();
        risk.setStatus(Risk.Status.OPEN);
        measure(RiskControl.Kind.IMPLEMENTED, 125, true, "hod");
        assertThatThrownBy(() -> decide(RiskReview.Outcome.ACCEPTED)).hasMessageContaining("needs more measures");
    }

    @Test
    void nobodyDecidesOnTheirOwnAssessmentAlsoAfterLoweringTheScore() {
        measure(RiskControl.Kind.IMPLEMENTED, 8, true, "hod");
        risk.setScoredById(9L);
        assertThatThrownBy(() -> decide(RiskReview.Outcome.ACCEPTED)).hasMessageContaining("someone else");
        score(4);
        assertThatThrownBy(() -> decide(RiskReview.Outcome.CLOSED)).hasMessageContaining("someone else");
        risk.setScoredById(7L);
        measure(RiskControl.Kind.IMPLEMENTED, 8, true, "head.qa");
        assertThatThrownBy(() -> decide(RiskReview.Outcome.CLOSED)).hasMessageContaining("someone else");
    }

    @Test
    void aLowRiskIsDecidedByOnePerson() {
        risk.setPeakRpn(null);
        score(8);
        risk.setScoredById(9L);
        assertThatCode(() -> decide(RiskReview.Outcome.ACCEPTED)).doesNotThrowAnyException();
    }
}
