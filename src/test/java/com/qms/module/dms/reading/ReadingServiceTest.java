package com.qms.module.dms.reading;

import com.qms.module.dms.access.DmsAccess;
import com.qms.module.dms.access.DmsPeople;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.dms.event.DocumentEvent;
import com.qms.module.dms.repository.DocumentDownloadLogRepository;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserGroupMemberRepository;
import com.qms.module.user.repository.UserGroupRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ReadingServiceTest {

    private final ReadingRuleRepository rules = mock(ReadingRuleRepository.class);
    private final ReadingRepository readings = mock(ReadingRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final DocumentAccessService access = mock(DocumentAccessService.class);
    private final DmsPeople people = mock(DmsPeople.class);
    private final List<DocumentEvent> events = new ArrayList<>();
    private final Map<List<Long>, Reading> stored = new LinkedHashMap<>();
    private final ReadingService service = new ReadingService(rules, readings, documents, mock(DocumentDownloadLogRepository.class), access,
            mock(DmsAccess.class), people, mock(UserGroupRepository.class), mock(UserGroupMemberRepository.class), e -> events.add((DocumentEvent) e));

    private final User asha = user(1L, "qa"), ben = user(2L, "qa"), cara = user(3L, "production");
    private final Document v1 = version(10L, "1.0", DocumentStatus.EFFECTIVE), v2 = version(11L, "1.1", DocumentStatus.DRAFT);

    @BeforeEach
    void setUp() {
        when(people.active()).thenReturn(List.of(asha, ben, cara));
        when(access.canReadInUse(any(Document.class), any(User.class))).thenReturn(true);
        when(documents.findAllVersionsByDocNumber("SOP-1")).thenReturn(List.of(v2, v1));
        when(readings.save(any())).thenAnswer(i -> { Reading r = i.getArgument(0); stored.put(List.of(r.getDocumentId(), r.getUserId()), r); return r; });
        when(readings.findByDocumentIdOrderByUserNameAsc(any())).thenAnswer(i -> stored.values().stream().filter(r -> r.getDocumentId().equals(i.getArgument(0))).toList());
        rules(rule(ReadingRule.Kind.DEPARTMENT, null, "QA", 14), rule(ReadingRule.Kind.PERSON, 2L, "Ben", 3));
    }

    @Test
    void asksEveryoneOnceWithTheShortestTime() {
        service.bringUpToDate("SOP-1");
        service.bringUpToDate("SOP-1");
        assertThat(stored).hasSize(2);
        assertThat(daysToRead(stored.get(List.of(10L, 1L)))).isEqualTo(14);
        assertThat(daysToRead(stored.get(List.of(10L, 2L)))).isEqualTo(3);
        assertThat(events).hasSize(1);
        assertThat(events.get(0).people()).containsExactlyInAnyOrder(1L, 2L);
    }

    @Test
    void anApprovedVersionIsReadBeforeItsEffectiveDate() {
        LocalDate today = LocalDate.now(com.qms.common.util.ZoneIds.app());
        v2.setStatus(DocumentStatus.APPROVED);
        service.bringUpToDate("SOP-1");
        assertThat(stored.get(List.of(11L, 1L)).isOpen()).isTrue();
        assertThat(stored.get(List.of(10L, 1L)).isOpen()).isTrue();   // the version in use still has to be known
        v2.setEffectiveDate(today.plusDays(5));
        service.bringUpToDate("SOP-1");
        assertThat(stored.get(List.of(11L, 1L)).getDueOn()).isEqualTo(today.plusDays(4));
        assertThat(stored.get(List.of(11L, 2L)).getDueOn()).isEqualTo(today.plusDays(3));   // was shorter already
        v2.setStatus(DocumentStatus.WITHDRAWN);
        service.bringUpToDate("SOP-1");
        assertThat(stored.get(List.of(11L, 1L)).isOpen()).isFalse();
        assertThat(stored.get(List.of(10L, 1L)).isOpen()).isTrue();
    }

    @Test
    void aNewVersionIsReadAgainAndTheOldOneNoLonger() {
        service.bringUpToDate("SOP-1");
        stored.get(List.of(10L, 1L)).setReadAt(java.time.LocalDateTime.now());
        v1.setStatus(DocumentStatus.SUPERSEDED);
        v2.setStatus(DocumentStatus.EFFECTIVE);
        service.bringUpToDate("SOP-1");
        assertThat(stored.get(List.of(10L, 1L)).getEndedAt()).isNull();      // what was read stays read
        assertThat(stored.get(List.of(10L, 2L)).isOpen()).isFalse();
        assertThat(stored.get(List.of(11L, 1L)).isOpen()).isTrue();
        assertThat(stored.get(List.of(11L, 2L)).isOpen()).isTrue();
    }

    @Test
    void leavesOutPeopleWhoMayNotOpenItAndThoseTakenOffTheList() {
        when(access.canReadInUse(v1, asha)).thenReturn(false);
        service.bringUpToDate("SOP-1");
        assertThat(stored).containsOnlyKeys(List.of(10L, 2L));
        rules();
        service.bringUpToDate("SOP-1");
        assertThat(stored.get(List.of(10L, 2L)).isOpen()).isFalse();
    }

    private void rules(ReadingRule... list) { when(rules.findByDocNumberAndEndedAtIsNullOrderByIdAsc("SOP-1")).thenReturn(List.of(list)); }

    private static ReadingRule rule(ReadingRule.Kind kind, Long target, String name, int days) {
        return ReadingRule.builder().docNumber("SOP-1").kind(kind).targetId(target).targetName(name).days(days).build();
    }

    private User user(Long id, String department) {
        User u = new User();
        u.setId(id);
        u.setUsername("user" + id);
        when(access.departmentsOf(u)).thenReturn(Set.of(department));
        return u;
    }

    private static Document version(Long id, String version, DocumentStatus status) {
        Document d = Document.builder().docNumber("SOP-1").version(version).status(status).build();
        d.setId(id);
        return d;
    }

    private static long daysToRead(Reading r) { return java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(com.qms.common.util.ZoneIds.app()), r.getDueOn()); }
}
