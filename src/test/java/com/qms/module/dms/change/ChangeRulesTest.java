package com.qms.module.dms.change;

import com.qms.module.dms.access.DmsPeople;
import com.qms.module.dms.change.ChangeRequest.Kind;
import com.qms.module.dms.change.ChangeRequest.Status;
import com.qms.module.dms.entity.Document;
import com.qms.module.user.entity.User;
import com.qms.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** How change requests hold back, follow and close with the versions that carry them out. */
class ChangeRulesTest {

    private final ChangeRequestRepository requests = mock(ChangeRequestRepository.class);
    private final ChangeItemRepository items = mock(ChangeItemRepository.class);
    private final ChangeStepRepository steps = mock(ChangeStepRepository.class);
    private final DmsPeople people = mock(DmsPeople.class);
    private final ChangeRules rules = new ChangeRules(requests, items, steps, people, e -> { });
    private final Document doc = Document.builder().docNumber("SOP-1").version("1.1").build();

    @BeforeEach
    void setUp() {
        doc.setId(7L);
        UserPrincipal me = mock(UserPrincipal.class);
        when(me.getId()).thenReturn(1L);
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(me, null));
        when(requests.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @AfterEach
    void tearDown() { SecurityContextHolder.clearContext(); }

    private static User user(long id) { User u = new User(); u.setId(id); return u; }

    private ChangeRequest accepted(Kind kind) {
        return ChangeRequest.builder().id(3L).number("DCR-2026-0003").kind(kind).status(Status.ACCEPTED).docNumber("SOP-1").requestedById(2L).title("SOP").build();
    }

    @Test
    void someoneElseMustBeAbleToDecide() {
        when(people.allowedTo(any())).thenReturn(List.of(user(1)));
        assertThatThrownBy(() -> rules.raise(Kind.RETIRE, doc, "SOP", "old", null)).hasMessageContaining("Nobody else");
        when(people.allowedTo(any())).thenReturn(List.of(user(1), user(2)));
        when(requests.findNumbersStartingWith(any())).thenReturn(List.of("DCR-" + LocalDate.now().getYear() + "-0009"));
        assertThat(rules.raise(Kind.CHANGE, doc, "SOP", "old", null).getNumber()).endsWith("-0010");
        verify(items, atLeast(5)).save(any());
    }

    @Test
    void aNewVersionCarriesOutTheAcceptedRequests() {
        ChangeRequest r = accepted(Kind.CHANGE);
        when(requests.findByDocNumberOrderByIdDesc("SOP-1")).thenReturn(List.of(r));
        rules.carryOut(doc, null, true);
        assertThat(r.getDocumentId()).isEqualTo(7L);
        r.setStatus(Status.OPEN);
        assertThatThrownBy(() -> rules.carryOut(doc, null, true)).hasMessageContaining("needs an accepted change request");
        when(requests.findAllById(List.of(3L))).thenReturn(List.of(r));
        assertThatThrownBy(() -> rules.carryOut(doc, List.of(3L), false)).hasMessageContaining("not an accepted request");
    }

    @Test
    void anOpenActionHoldsTheVersionBackAndKeepsTheRequestOpen() {
        ChangeRequest r = accepted(Kind.CHANGE);
        ChangeItem i = ChangeItem.builder().requestId(3L).area("Training").affected(true).action("Train operators").build();
        when(requests.findByDocumentIdAndStatus(7L, Status.ACCEPTED)).thenReturn(List.of(r));
        when(items.findByRequestIdOrderByIdAsc(3L)).thenReturn(List.of(i));
        assertThat(rules.releaseProblem(doc)).contains("Train operators");
        rules.wentLive(doc);
        assertThat(r.getStatus()).isEqualTo(Status.ACCEPTED);
        i.setDoneAt(java.time.LocalDateTime.now());
        assertThat(rules.releaseProblem(doc)).isNull();
        rules.wentLive(doc);
        assertThat(r.getStatus()).isEqualTo(Status.DONE);
    }

    @Test
    void aRequestThatWasPutOffComesBackOnItsDay() {
        ChangeRequest r = accepted(Kind.CHANGE);
        r.setStatus(Status.DEFERRED);
        r.setDeferredUntil(LocalDate.now());
        when(requests.findByStatusAndDeferredUntilLessThanEqual(any(), any())).thenReturn(List.of(r));
        rules.resumeDeferred();
        assertThat(r.getStatus()).isEqualTo(Status.OPEN);
        assertThat(r.getDeferredUntil()).isNull();
        verify(steps).save(argThat(s -> s.getAction().equals("RESUMED")));
    }
}
