package com.qms.module.dms.copy;

import com.qms.common.exception.AppException;
import com.qms.module.dms.access.*;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.enums.*;
import com.qms.module.dms.event.DocumentEvent;
import com.qms.module.dms.repository.*;
import com.qms.module.dms.service.*;
import com.qms.module.user.entity.User;
import com.qms.security.UserPrincipal;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Numbers, recall and outcome of issued copies. */
class CopyServiceTest {

    private static final long QA = 1, KEEPER = 2;

    private final List<DocumentCopy> db = new ArrayList<>();
    private final List<DocumentEvent> events = new ArrayList<>();
    private final DocumentCopyRepository copies = mock(DocumentCopyRepository.class);
    private final DmsAccess permissions = mock(DmsAccess.class);
    private final DocumentFiles files = mock(DocumentFiles.class);
    private final Document doc = Document.builder().docNumber("SOP-1").version("1.0").title("T").status(DocumentStatus.EFFECTIVE)
            .accessLevel(AccessLevel.PUBLIC).mimeType("application/pdf").build();
    private CopyService service;

    @BeforeEach
    void setUp() {
        doc.setId(10L);
        DocumentRepository documents = mock(DocumentRepository.class);
        when(documents.findByIdAndIsDeletedFalse(10L)).thenReturn(Optional.of(doc));
        when(documents.findById(10L)).thenReturn(Optional.of(doc));
        DocumentAccessService access = mock(DocumentAccessService.class);
        when(access.requireReadable(any())).thenAnswer(i -> i.getArgument(0));
        when(access.canSeeTitle(any())).thenReturn(true);
        DmsSettingsRepository settings = mock(DmsSettingsRepository.class);
        when(settings.current()).thenReturn(new DmsSettings());
        DmsPeople people = mock(DmsPeople.class);
        User keeper = new User(); keeper.setId(KEEPER); keeper.setUsername("keeper");
        when(people.findActive(KEEPER)).thenReturn(Optional.of(keeper));
        when(copies.save(any())).thenAnswer(i -> {
            DocumentCopy c = i.getArgument(0);
            if (c.getId() == null) { c.setId(db.size() + 1L); db.add(c); }
            return c;
        });
        when(copies.findById(any())).thenAnswer(i -> db.stream().filter(c -> c.getId().equals(i.getArgument(0))).findFirst());
        when(copies.lastNumber(any(), any())).thenAnswer(i -> db.stream().filter(c -> c.getType() == i.getArgument(1)).mapToInt(DocumentCopy::getSequenceNo).max().orElse(0));
        when(copies.findByDocumentIdAndStatusIn(any(), any())).thenAnswer(i -> db.stream().filter(c -> ((Collection<?>) i.getArgument(1)).contains(c.getStatus())).toList());
        when(files.copies(any(), any())).thenReturn(new byte[]{1});
        when(permissions.has(any())).thenReturn(true);
        doCallRealMethod().when(permissions).require(any(DmsAction[].class));
        service = new CopyService(copies, mock(CopyEventRepository.class), mock(CopyRequestRepository.class), settings, documents,
                mock(DocumentDownloadLogRepository.class), access, permissions, people, files, mock(com.qms.module.dms.design.Receipt.class), e -> events.add((DocumentEvent) e));
        as(QA);
    }

    @AfterEach
    void tearDown() { SecurityContextHolder.clearContext(); }

    private static void as(long id) {
        UserPrincipal p = mock(UserPrincipal.class);
        when(p.getId()).thenReturn(id);
        when(p.getUsername()).thenReturn("user" + id);
        TestingAuthenticationToken t = new TestingAuthenticationToken(p, null);
        SecurityContextHolder.getContext().setAuthentication(t);
    }

    private void issue(int quantity) {
        service.issue(10L, new CopyDtos.Issue(DocumentCopyType.CONTROLLED, null, quantity, new CopyDtos.Keeper(KEEPER, null, "Production", "Line 2"), "Needed at the line", null, null, null));
    }

    @Test
    void everyCopyGetsItsOwnNumberAndNumbersAreNotUsedAgain() {
        issue(2);
        service.close(2L, new CopyDtos.Close(CopyStatus.VOID, "Printed twice"));
        issue(1);
        assertThat(db).extracting(DocumentCopy::getCopyNumber).containsExactly("SOP-1/CC-001", "SOP-1/CC-002", "SOP-1/CC-003");
        assertThat(db).extracting(DocumentCopy::getCheckCode).doesNotHaveDuplicates();
    }

    @Test
    void aReplacementIsLinkedAndClosesTheOldCopy() {
        issue(1);
        service.replace(1L, new CopyDtos.Replace(CopyStatus.LOST, "Not found at the line"));
        assertThat(db.get(0).getStatus()).isEqualTo(CopyStatus.LOST);
        assertThat(db.get(1).getReplacesId()).isEqualTo(1L);
        assertThat(db.get(1).getLocation()).isEqualTo("Line 2");
        assertThatThrownBy(() -> service.replace(1L, new CopyDtos.Replace(CopyStatus.LOST, "Again"))).hasMessageContaining("already closed");
    }

    @Test
    void aNewVersionRecallsCopiesInUseAndTellsTheKeeperOnce() {
        issue(3);
        service.close(3L, new CopyDtos.Close(CopyStatus.RETURNED, "Not needed"));
        events.clear();
        assertThat(service.recallAll(doc, "Version 2.0 is effective")).isEqualTo(2);
        assertThat(db).extracting(DocumentCopy::getStatus).containsExactly(CopyStatus.RECALLED, CopyStatus.RECALLED, CopyStatus.RETURNED);
        assertThat(events).singleElement().satisfies(e -> {
            assertThat(e.kind()).isEqualTo(DocumentEvent.Kind.COPY_RECALLED);
            assertThat(e.people()).containsExactly(KEEPER);
            assertThat(e.note()).startsWith("SOP-1/CC-001, CC-002.");
        });
    }

    @Test
    void theKeeperConfirmsAndReturnsButCannotVoid() {
        issue(1);
        when(permissions.has(any())).thenReturn(false);
        as(KEEPER);
        assertThatThrownBy(() -> service.close(1L, new CopyDtos.Close(CopyStatus.RETURNED, "Early"))).isInstanceOf(AppException.class);
        service.receive(1L);
        assertThat(db.get(0).getReceivedAt()).isNotNull();
        service.recallAll(doc, "New version");
        assertThatThrownBy(() -> service.close(1L, new CopyDtos.Close(CopyStatus.VOID, "x"))).isInstanceOf(AppException.class);
        service.close(1L, new CopyDtos.Close(CopyStatus.DESTROYED, "Shredded"));
        assertThat(db.get(0).getStatus()).isEqualTo(CopyStatus.DESTROYED);
    }

    @Test
    void whatACopyNeeds() {
        CopyDtos.Keeper place = new CopyDtos.Keeper(null, null, null, "Lab"), nobody = new CopyDtos.Keeper(null, " ", null, null);
        assertThatThrownBy(() -> service.issue(10L, new CopyDtos.Issue(DocumentCopyType.CONTROLLED, null, 1, nobody, "x", null, null, null))).hasMessageContaining("who gets the copy");
        assertThatThrownBy(() -> service.issue(10L, new CopyDtos.Issue(DocumentCopyType.REFERENCE, null, 1, place, "x", null, null, null))).hasMessageContaining("last day");
        assertThatThrownBy(() -> service.issue(10L, new CopyDtos.Issue(DocumentCopyType.REFERENCE, null, 1, place, "x", LocalDate.now().minusDays(1), null, null))).hasMessageContaining("future");
        assertThatThrownBy(() -> service.issue(10L, new CopyDtos.Issue(DocumentCopyType.CONTROLLED, DocumentCopy.Medium.ELECTRONIC, 1, place, "x", null, null, null))).hasMessageContaining("Choose the person");
        doc.setStatus(DocumentStatus.SUPERSEDED);
        assertThatThrownBy(() -> issue(1)).hasMessageContaining("effective");
        assertThat(db).isEmpty();
    }

    @Test
    void aCertifiedCopyNeedsItsPermissionAndStatementAndIsNotRecalled() {
        java.util.function.Function<String, CopyDtos.Issue> certified = text -> new CopyDtos.Issue(DocumentCopyType.CERTIFIED, null, 1, new CopyDtos.Keeper(null, "Authority", null, null), "Inspection", null, null, text);
        assertThatThrownBy(() -> service.issue(10L, certified.apply(" "))).hasMessageContaining("what you certify");
        when(permissions.has(DmsAction.CERTIFY)).thenReturn(false);
        assertThatThrownBy(() -> service.issue(10L, certified.apply("True copy"))).hasMessageContaining("Certify True Copies");
        when(permissions.has(DmsAction.CERTIFY)).thenReturn(true);
        doc.setSha256Checksum("abc");
        service.issue(10L, certified.apply("True copy"));
        assertThat(db).singleElement().satisfies(c -> { assertThat(c.getCopyNumber()).isEqualTo("SOP-1/TC-001"); assertThat(c.getSourceChecksum()).isEqualTo("abc"); });
        assertThat(service.recallAll(doc, "Version 2.0 is effective")).isZero();
    }
}
