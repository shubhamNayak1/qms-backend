package com.qms.module.dms.service;

import com.qms.module.dms.entity.DocumentReview;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.service.AuditValueSerializer;
import com.qms.module.dms.access.*;
import com.qms.module.dms.dto.request.*;
import com.qms.module.dms.dto.response.DocumentResponse;
import com.qms.module.dms.copy.*;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentDownloadLog;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.dms.event.DocumentEvent;
import com.qms.module.dms.repository.*;
import com.qms.module.dms.service.storage.StorageService;
import com.qms.module.dms.workflow.DocumentWorkflowService;
import com.qms.module.dms.type.*;
import com.qms.module.user.entity.User;
import com.qms.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Versions, approval, effective dates and reading of a DMS document. */
class DocumentLifecycleTest {

    private static final long AUTHOR = 1, APPROVER = 2, SECOND = 3;

    private final List<Document> db = new ArrayList<>();
    private final List<DocumentDownloadLog> logs = new ArrayList<>();
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final DocumentDownloadLogRepository downloads = mock(DocumentDownloadLogRepository.class);
    private final DocumentFiles files = mock(DocumentFiles.class);
    private final CopyService copies = mock(CopyService.class);
    private final DmsSettingsRepository settings = mock(DmsSettingsRepository.class);
    private final DmsSettings rules = new DmsSettings();
    private final StorageService storage = mock(StorageService.class);
    private final FileValidator validator = mock(FileValidator.class);
    private final DocumentAccessService access = mock(DocumentAccessService.class);
    private final DocumentReviewRepository reviews = mock(DocumentReviewRepository.class);
    private final DmsAccess permissions = mock(DmsAccess.class);
    private final DmsPeople people = mock(DmsPeople.class);
    private final List<DocumentEvent> events = new ArrayList<>();
    private final DocumentTypeService types = mock(DocumentTypeService.class);
    private final DocumentType type = DocumentType.builder().code("SOP").name("SOP").build();
    private final com.qms.module.dms.change.ChangeRules changes = mock(com.qms.module.dms.change.ChangeRules.class);
    private final com.qms.module.dms.relation.Dependents dependents = mock(com.qms.module.dms.relation.Dependents.class);
    private DocumentService service;

    @BeforeEach
    void setUp() {
        DocumentWorkflowService workflow = new DocumentWorkflowService(mock(DocumentApprovalRepository.class));
        ReflectionTestUtils.setField(workflow, "requiredApprovers", 1);
        service = new DocumentService(documents, mock(DocumentApprovalRepository.class), downloads, storage, validator,
                workflow, mock(AuditValueSerializer.class), files, copies, settings,
                mock(ArchivedDownloadLogRepository.class), reviews, mock(DocumentNumberService.class),
                access, permissions, people, types, changes, mock(com.qms.module.dms.reading.ReadingService.class), mock(com.qms.module.dms.text.DocumentTextService.class),
                mock(com.qms.module.dms.retention.RetentionService.class), mock(com.qms.module.dms.personal.FavouriteRepository.class), dependents, event -> events.add((DocumentEvent) event));
        when(permissions.has(any())).thenReturn(true);
        when(permissions.mayWork(any())).thenCallRealMethod();
        doCallRealMethod().when(permissions).require(any(DmsAction[].class));
        List<User> all = List.of(user(AUTHOR), user(APPROVER), user(SECOND));
        when(people.allowedTo(any())).thenReturn(all);
        when(people.actingFor(any())).thenAnswer(i -> Set.of((Long) i.getArgument(0)));
        when(types.of(any())).thenReturn(type);
        when(types.forNew(any())).thenReturn(type);
        when(people.findActive(any())).thenAnswer(i -> all.stream().filter(u -> u.getId().equals(i.getArgument(0))).findFirst());
        when(documents.findById(any())).thenAnswer(i -> db.stream().filter(d -> d.getId().equals(i.getArgument(0))).findFirst());
        when(documents.findAllVersionsByDocNumber(any())).thenAnswer(i -> db.stream()
                .sorted(Comparator.comparing(Document::getMajorVersion).thenComparing(Document::getMinorVersion).reversed()).toList());
        when(documents.save(any())).thenAnswer(i -> {
            Document d = i.getArgument(0);
            if (d.getId() == null) { d.setId(db.size() + 1L); db.add(d); }
            return d;
        });
        when(downloads.save(any())).thenAnswer(i -> {
            DocumentDownloadLog l = i.getArgument(0);
            if (l.getId() == null) { l.setId(logs.size() + 1L); logs.add(l); }
            return l;
        });
        when(downloads.findByDocumentAndUser(any(), any())).thenAnswer(i -> logs.stream()
                .filter(l -> l.getDocumentId().equals(i.getArgument(0)) && l.getUserId().equals(i.getArgument(1))).toList());
        when(downloads.findByIdAndUserId(any(), any())).thenAnswer(i -> logs.stream()
                .filter(l -> l.getId().equals(i.getArgument(0)) && l.getUserId().equals(i.getArgument(1))).findFirst());
        when(access.requireReadable(any())).thenAnswer(i -> i.getArgument(0));
        when(access.canRead(any(Document.class))).thenReturn(true);
        when(validator.validateAndDetectMimeType(any())).thenReturn("application/pdf");
        when(storage.retrieve(any())).thenAnswer(i -> new ByteArrayInputStream(new byte[]{1}));
        when(settings.current()).thenReturn(rules);
        when(files.unmarked(any())).thenReturn("original".getBytes());
        when(files.marked(any(), any())).thenReturn("marked".getBytes());
        as(AUTHOR);
    }

    @AfterEach
    void tearDown() { SecurityContextHolder.clearContext(); }

    private static User user(long id) {
        User u = new User();
        u.setId(id);
        u.setUsername("user" + id);
        return u;
    }

    private static SubmitRequest to(Long... approvers) {
        SubmitRequest r = new SubmitRequest();
        r.setApproverIds(List.of(approvers));
        return r;
    }

    private void lacks(DmsAction... actions) {
        for (DmsAction a : actions) when(permissions.has(a)).thenReturn(false);
    }

    private static ApprovalRequest saying(String text) {
        ApprovalRequest r = new ApprovalRequest();
        r.setComments(text);
        return r;
    }

    private static void as(long userId) {
        UserPrincipal p = mock(UserPrincipal.class);
        when(p.getId()).thenReturn(userId);
        when(p.getUsername()).thenReturn("user" + userId);
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(p, null, "ROLE_QA_HEAD"));
    }

    private Document doc(String version, DocumentStatus status) {
        String[] v = version.split("\\.");
        Document d = Document.builder().docNumber("DOC-1").version(version)
                .majorVersion(Integer.valueOf(v[0])).minorVersion(Integer.valueOf(v[1])).title("SOP")
                .category("SOP").status(status).authorId(AUTHOR).authorName("user1")
                .originalFilename("a.pdf").storageKey("k").mimeType("application/pdf").fileSizeBytes(1L).build();
        d.setId(db.size() + 1L);
        db.add(d);
        return d;
    }

    private DocumentResponse newVersion(Document parent) {
        UploadRequest req = new UploadRequest();
        req.setTitle("SOP");
        return service.uploadNewVersion(parent.getId(), new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[]{1}), null, req);
    }

    private void approve(long id) { as(APPROVER); service.approve(id, new ApprovalRequest()); as(AUTHOR); }

    private DocumentResponse publish(long id, LocalDate date) {
        PublishRequest req = new PublishRequest();
        req.setEffectiveDate(date);
        return service.publish(id, req);
    }

    @Test
    void theLiveVersionStaysEffectiveUntilTheNewOneReplacesIt() {
        Document v1 = doc("1.0", DocumentStatus.EFFECTIVE);
        long v2 = newVersion(v1).getId();
        assertThat(v1.getStatus()).isEqualTo(DocumentStatus.EFFECTIVE);
        service.submit(v2, to());
        approve(v2);
        assertThat(v1.getStatus()).isEqualTo(DocumentStatus.EFFECTIVE);
        assertThat(publish(v2, null).getStatus()).isEqualTo(DocumentStatus.EFFECTIVE);
        assertThat(v1.getStatus()).isEqualTo(DocumentStatus.SUPERSEDED);
    }

    @Test
    void aWithdrawnDraftLeavesTheLiveVersionAndItsNumberIsNotReused() {
        Document v1 = doc("1.0", DocumentStatus.EFFECTIVE);
        service.withdraw(newVersion(v1).getId(), "Not needed");
        assertThat(v1.getStatus()).isEqualTo(DocumentStatus.EFFECTIVE);
        assertThat(newVersion(v1).getVersion()).isEqualTo("1.2");
    }

    @Test
    void onlyOneVersionIsInProgressAtATime() {
        Document v1 = doc("1.0", DocumentStatus.EFFECTIVE);
        newVersion(v1);
        assertThatThrownBy(() -> newVersion(v1)).isInstanceOf(AppException.class)
                .hasMessageContaining("Version 1.1 is still in progress");
    }

    @Test
    void aReturnedVersionIsCorrectedOnce() {
        Document returned = doc("1.0", DocumentStatus.REJECTED);
        DocumentResponse corrected = newVersion(returned);
        assertThat(corrected.getVersion()).isEqualTo("2.0");
        db.get(1).setStatus(DocumentStatus.EFFECTIVE);
        assertThatThrownBy(() -> newVersion(returned)).hasMessageContaining("current version");
    }

    @Test
    void aSupersededVersionCanBeRevisedOnlyWhenNothingReplacedIt() {
        Document v1 = doc("1.0", DocumentStatus.SUPERSEDED);
        Document v2 = doc("1.1", DocumentStatus.WITHDRAWN);
        assertThat(service.getById(v1.getId()).getNewVersionProblem()).isNull();
        v2.setStatus(DocumentStatus.EFFECTIVE);
        assertThat(service.getById(v1.getId()).getNewVersionProblem()).isNotNull();
        assertThat(service.getById(v2.getId()).getNewVersionProblem()).isNull();
    }

    @Test
    void theAuthorCannotApprove() {
        Document d = doc("1.0", DocumentStatus.UNDER_REVIEW);
        assertThatThrownBy(() -> service.approve(d.getId(), new ApprovalRequest())).hasMessageContaining("someone else must approve");
        assertThat(d.getStatus()).isEqualTo(DocumentStatus.UNDER_REVIEW);
        approve(d.getId());
        assertThat(d.getStatus()).isEqualTo(DocumentStatus.APPROVED);
    }

    @Test
    void aFutureEffectiveDateWaitsForTheDay() {
        LocalDate today = LocalDate.now(ZoneIds.app());
        Document v1 = doc("1.0", DocumentStatus.EFFECTIVE);
        Document v2 = doc("1.1", DocumentStatus.APPROVED);
        DocumentResponse res = publish(v2.getId(), today.plusDays(5));
        assertThat(res.getStatus()).isEqualTo(DocumentStatus.APPROVED);
        assertThat(res.isScheduled()).isTrue();
        assertThat(v1.getStatus()).isEqualTo(DocumentStatus.EFFECTIVE);

        service.activateScheduled(v2.getId());
        assertThat(v2.getStatus()).isEqualTo(DocumentStatus.EFFECTIVE);
        assertThat(v1.getStatus()).isEqualTo(DocumentStatus.SUPERSEDED);
    }

    @Test
    void anUnscheduledApprovalIsNotActivated() {
        Document d = doc("1.0", DocumentStatus.APPROVED);
        assertThatThrownBy(() -> service.activateScheduled(d.getId())).hasMessageContaining("not scheduled");
    }

    @Test
    void readingIsConfirmedOncePerPerson() {
        Document d = doc("1.0", DocumentStatus.EFFECTIVE);
        String logId = service.download(d.getId(), DocumentDownloadLog.Kind.MARKED, new MockHttpServletRequest()).getHeaders().getFirst("X-Download-Log-Id");
        assertThat(logId).isNotNull();
        assertThat(service.getById(d.getId()).getReadLogId()).isEqualTo(Long.valueOf(logId));

        service.acknowledge(Long.valueOf(logId));
        assertThat(service.getById(d.getId()).getReadAcknowledgedAt()).isNotNull();
        assertThat(service.download(d.getId(), DocumentDownloadLog.Kind.MARKED, new MockHttpServletRequest()).getHeaders()).doesNotContainKey("X-Download-Log-Id");

        as(APPROVER);
        assertThatThrownBy(() -> service.acknowledge(Long.valueOf(logId))).isInstanceOf(AppException.class);
    }

    @Test
    void draftsAndUncontrolledDocumentsAskForNoReading() {
        Document draft = doc("1.0", DocumentStatus.DRAFT);
        Document free = doc("1.1", DocumentStatus.EFFECTIVE);
        free.setIsControlled(false);
        for (Document d : List.of(draft, free)) {
            assertThat(service.download(d.getId(), DocumentDownloadLog.Kind.MARKED, new MockHttpServletRequest()).getHeaders()).doesNotContainKey("X-Download-Log-Id");
        }
    }

    @Test
    void someoneWhoMayNotReadTheDocumentCannotChangeItOrSeeItsHistory() {
        Document d = doc("1.0", DocumentStatus.UNDER_REVIEW);
        when(access.requireReadable(any())).thenThrow(AppException.notFound("Document", d.getId()));
        when(access.canRead(any(Document.class))).thenReturn(false);
        as(APPROVER);
        long id = d.getId();
        assertThatThrownBy(() -> service.approve(id, new ApprovalRequest())).hasMessageContaining("not found");
        assertThatThrownBy(() -> service.reject(id, new ApprovalRequest())).hasMessageContaining("not found");
        assertThatThrownBy(() -> service.submit(id, to())).hasMessageContaining("not found");
        assertThatThrownBy(() -> service.withdraw(id, "x")).hasMessageContaining("not found");
        assertThatThrownBy(() -> publish(id, null)).hasMessageContaining("not found");
        assertThatThrownBy(() -> service.retire(id, "x")).hasMessageContaining("not found");
        assertThatThrownBy(() -> service.updateMetadata(id, new UpdateDocumentRequest())).hasMessageContaining("not found");
        assertThatThrownBy(() -> newVersion(d)).hasMessageContaining("not found");
        assertThatThrownBy(() -> service.getApprovals(id)).hasMessageContaining("not found");
        assertThatThrownBy(() -> service.getReaders(id)).hasMessageContaining("not found");
        assertThatThrownBy(() -> service.getVersionHistory("DOC-1")).hasMessageContaining("not found");
        assertThat(d.getStatus()).isEqualTo(DocumentStatus.UNDER_REVIEW);
    }

    @Test
    void aDraftDateCanBeEmptied() {
        Document d = doc("1.0", DocumentStatus.DRAFT);
        d.setReviewDate(LocalDate.now().plusDays(9));
        UpdateDocumentRequest req = new UpdateDocumentRequest();
        req.setTitle("New title");
        service.updateMetadata(d.getId(), req);
        assertThat(d.getReviewDate()).isNotNull();
        req.setClearDates(Set.of("reviewDate"));
        service.updateMetadata(d.getId(), req);
        assertThat(d.getReviewDate()).isNull();
        assertThat(d.getTitle()).isEqualTo("New title");
    }

    @Test
    void everyChosenApproverMustApproveAndNobodyElseMay() {
        Document d = doc("1.0", DocumentStatus.DRAFT);
        service.submit(d.getId(), to(APPROVER, SECOND));
        assertThat(events).extracting(DocumentEvent::kind).containsExactly(DocumentEvent.Kind.SUBMITTED);
        approve(d.getId());
        assertThat(d.getStatus()).isEqualTo(DocumentStatus.UNDER_REVIEW);
        assertThatThrownBy(() -> approve(d.getId())).isInstanceOf(AppException.class);
        as(SECOND);
        service.approve(d.getId(), new ApprovalRequest());
        assertThat(d.getStatus()).isEqualTo(DocumentStatus.APPROVED);
        assertThat(d.getApprovals()).hasSize(2);
    }

    @Test
    void theAuthorCannotBeChosenAsApprover() {
        Document d = doc("1.0", DocumentStatus.DRAFT);
        assertThatThrownBy(() -> service.submit(d.getId(), to(AUTHOR))).hasMessageContaining("can't approve");
        assertThat(d.getStatus()).isEqualTo(DocumentStatus.DRAFT);
    }

    @Test
    void approversCanBeReplacedWhileInReview() {
        Document d = doc("1.0", DocumentStatus.DRAFT);
        service.submit(d.getId(), to(APPROVER));
        service.changeApprovers(d.getId(), to(SECOND));
        assertThatThrownBy(() -> approve(d.getId())).hasMessageContaining("Other people were chosen");
        assertThat(events.get(events.size() - 1).people()).containsExactly(SECOND);
        as(SECOND);
        service.approve(d.getId(), new ApprovalRequest());
        assertThat(d.getStatus()).isEqualTo(DocumentStatus.APPROVED);
    }

    @Test
    void returningNeedsAReasonAndClosesTheOpenRequests() {
        Document d = doc("1.0", DocumentStatus.DRAFT);
        service.submit(d.getId(), to(APPROVER, SECOND));
        as(APPROVER);
        assertThatThrownBy(() -> service.reject(d.getId(), saying(" "))).hasMessageContaining("what needs to change");
        service.reject(d.getId(), saying("Fix step 4"));
        assertThat(d.getStatus()).isEqualTo(DocumentStatus.REJECTED);
        assertThat(DocumentWorkflowService.pendingOf(d)).isEmpty();
    }

    @Test
    void eachStepNeedsItsPermission() {
        Document review = doc("1.0", DocumentStatus.UNDER_REVIEW);
        Document approved = doc("1.1", DocumentStatus.APPROVED);
        lacks(DmsAction.APPROVE, DmsAction.PUBLISH, DmsAction.UPDATE);
        as(APPROVER);
        assertThatThrownBy(() -> service.approve(review.getId(), new ApprovalRequest())).hasMessageContaining("\"Approve Documents\"");
        assertThatThrownBy(() -> publish(approved.getId(), null)).hasMessageContaining("\"Make Documents Effective\"");
        // Upload covers one's own documents only.
        assertThatThrownBy(() -> service.withdraw(review.getId(), "x")).hasMessageContaining("\"Update Documents\"");
        as(AUTHOR);
        assertThat(service.withdraw(review.getId(), "x").getClosingReason()).isEqualTo("x");
    }

    @Test
    void theButtonsMatchWhatTheServerAllows() {
        Document d = doc("1.0", DocumentStatus.UNDER_REVIEW);
        assertThat(service.getById(d.getId()).getActions()).contains("withdraw", "approvers").doesNotContain("approve", "publish");
        as(APPROVER);
        assertThat(service.getById(d.getId()).getActions()).contains("approve", "reject");
        lacks(DmsAction.values());
        assertThat(service.getById(d.getId()).getActions()).containsExactly("view");
    }

    @Test
    void aPeriodicReviewMovesTheReviewDate() {
        LocalDate today = LocalDate.now(ZoneIds.app());
        Document d = doc("1.0", DocumentStatus.EFFECTIVE);
        d.setReviewDate(today.minusDays(3));
        ReviewRequest req = new ReviewRequest();
        req.setComments("Still correct");
        req.setNextReviewDate(today);
        assertThatThrownBy(() -> service.review(d.getId(), req)).hasMessageContaining("in the future");
        req.setNextReviewDate(today.plusYears(1));
        service.review(d.getId(), req);
        assertThat(d.getReviewDate()).isEqualTo(today.plusYears(1));
        verify(reviews).save(argThat(r -> r.getDueDate().equals(today.minusDays(3))));

        lacks(DmsAction.VIEW_ALL);
        as(APPROVER);
        assertThatThrownBy(() -> service.review(d.getId(), req)).hasMessageContaining("Only the owner");
    }

    @Test
    void aNewOwnerAlsoGetsTheVersionInProgress() {
        Document live = doc("1.0", DocumentStatus.EFFECTIVE);
        Document draft = doc("1.1", DocumentStatus.DRAFT);
        Document old = doc("0.9", DocumentStatus.SUPERSEDED);
        service.changeOwner(live.getId(), SECOND, "Moved");
        assertThat(live.getOwnerId()).isEqualTo(SECOND);
        assertThat(draft.getOwnerId()).isEqualTo(SECOND);
        assertThat(old.getOwnerId()).isNull();
    }

    // ── Marked downloads and copies ──────────────────────────

    private String fileOf(Document d, DocumentDownloadLog.Kind kind) {
        return new String(Objects.requireNonNull(service.download(d.getId(), kind, new MockHttpServletRequest()).getBody()));
    }

    private Document stored(DocumentStatus status) {
        Document d = Document.builder().docNumber("SOP-1").version("1.0").majorVersion(1).minorVersion(0).title("T").status(status)
                .category("SOP").accessLevel(com.qms.module.dms.enums.AccessLevel.PUBLIC).mimeType("application/pdf").originalFilename("a.pdf").storageKey("k")
                .authorId(AUTHOR).ownerId(AUTHOR).isControlled(false).downloadCount(0L).build();
        d.setApprovals(new ArrayList<>());
        d.setId(db.size() + 1L);
        db.add(d);
        return d;
    }

    @Test
    void anEffectivePdfIsMarkedAndTheOriginalNeedsItsOwnPermission() {
        Document d = stored(DocumentStatus.EFFECTIVE);
        assertThat(fileOf(d, DocumentDownloadLog.Kind.MARKED)).isEqualTo("marked");
        assertThat(fileOf(d, DocumentDownloadLog.Kind.ORIGINAL)).isEqualTo("original");
        assertThat(logs).extracting(DocumentDownloadLog::getKind).containsExactly(DocumentDownloadLog.Kind.MARKED, DocumentDownloadLog.Kind.ORIGINAL);
        lacks(DmsAction.DOWNLOAD_ORIGINAL);
        assertThatThrownBy(() -> fileOf(d, DocumentDownloadLog.Kind.ORIGINAL)).isInstanceOf(AppException.class);
    }

    @Test
    void aDraftIsOnlyUnmarkedForThePeopleWhoWriteIt() {
        Document d = stored(DocumentStatus.DRAFT);
        lacks(DmsAction.UPDATE);
        assertThat(fileOf(d, DocumentDownloadLog.Kind.MARKED)).isEqualTo("original");
        as(APPROVER);
        assertThat(fileOf(d, DocumentDownloadLog.Kind.MARKED)).isEqualTo("marked");
    }

    @Test
    void aTypeWithoutDownloadsIsStillReadOnScreen() {
        Document d = stored(DocumentStatus.EFFECTIVE);
        rules.setNoDownloadCategories("SOP");
        assertThatThrownBy(() -> fileOf(d, DocumentDownloadLog.Kind.MARKED)).hasMessageContaining("Read it on screen");
        assertThat(fileOf(d, DocumentDownloadLog.Kind.VIEW)).isEqualTo("marked");
        assertThat(service.getById(d.getId()).getActions()).contains("view", "original").doesNotContain("download");
    }

    @Test
    void makingADocumentObsoleteRecallsItsCopies() {
        Document d = stored(DocumentStatus.EFFECTIVE);
        ObsoleteRequest r = new ObsoleteRequest();
        r.setReason("Process stopped");
        service.retire(d.getId(), r.getReason());
        verify(copies).recallAll(eq(d), contains("Process stopped"));
    }

    // ── Types, steps and details ─────────────────────────────

    private static UploadRequest upload(String title) {
        UploadRequest r = new UploadRequest();
        r.setTitle(title);
        r.setCategory("SOP");
        return r;
    }

    private static SubmitRequest steps(Long reviewer, Long approver) {
        SubmitRequest r = to(approver);
        r.setReviewerIds(List.of(reviewer));
        return r;
    }

    @Test
    void aReviewComesBeforeTheApprovalAndTakesAnotherPerson() {
        type.setReviewStep(true);
        Document d = doc("1.0", DocumentStatus.DRAFT);
        assertThatThrownBy(() -> service.submit(d.getId(), steps(APPROVER, APPROVER))).hasMessageContaining("different people");
        service.submit(d.getId(), steps(SECOND, APPROVER));
        assertThat(d.getStep()).isEqualTo(com.qms.module.dms.enums.ApprovalStep.REVIEW);
        assertThatThrownBy(() -> approve(d.getId())).hasMessageContaining("chosen to review");
        as(SECOND);
        service.approve(d.getId(), new ApprovalRequest());
        assertThat(d.getStatus()).isEqualTo(DocumentStatus.UNDER_REVIEW);
        assertThat(d.getStep()).isEqualTo(com.qms.module.dms.enums.ApprovalStep.APPROVAL);
        assertThat(events.get(events.size() - 1).kind()).isEqualTo(DocumentEvent.Kind.REVIEWED);
        assertThatThrownBy(() -> service.approve(d.getId(), new ApprovalRequest())).isInstanceOf(AppException.class);
        approve(d.getId());
        assertThat(d.getStatus()).isEqualTo(DocumentStatus.APPROVED);
    }

    @Test
    void someoneCanStandInForAnApproverAndIsNamed() {
        Document d = doc("1.0", DocumentStatus.DRAFT);
        service.submit(d.getId(), to(APPROVER));
        when(people.actingFor(SECOND)).thenReturn(Set.of(SECOND, APPROVER));
        as(SECOND);
        service.approve(d.getId(), new ApprovalRequest());
        assertThat(d.getStatus()).isEqualTo(DocumentStatus.APPROVED);
        assertThat(d.getApprovals().get(0).getApproverId()).isEqualTo(APPROVER);
        assertThat(d.getApprovals().get(0).getDecidedById()).isEqualTo(SECOND);
        assertThat(DocumentWorkflowService.hasApproved(d, SECOND)).isTrue();
    }

    @Test
    void aTypeCanMakeDetailsMandatoryAndBringItsReviewInterval() {
        type.setRequiredFields("department,reviewDate");
        type.setReviewMonths(24);
        assertThatThrownBy(() -> service.upload(new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[]{1}), null, upload("T")))
                .hasMessage("This document type also needs: Department.");
        Document d = doc("1.0", DocumentStatus.APPROVED);
        publish(d.getId(), null);
        assertThat(d.getReviewDate()).isEqualTo(d.getEffectiveDate().plusMonths(24));
    }

    @Test
    void aDocumentOnPaperNeedsAPlaceInsteadOfAFile() {
        UploadRequest r = upload("Old drawing");
        assertThatThrownBy(() -> service.upload(null, null, r)).hasMessageContaining("paper original");
        r.setPaperLocation("Archive room, shelf 4");
        long id = service.upload(null, null, r).getId();
        assertThat(service.getById(id).getActions()).doesNotContain("download", "view", "print");
        assertThatThrownBy(() -> service.download(id, DocumentDownloadLog.Kind.MARKED, new MockHttpServletRequest())).hasMessageContaining("shelf 4");
    }

    @Test
    void theSameTitleIsOnlyUploadedOnPurpose() {
        Document other = doc("1.0", DocumentStatus.EFFECTIVE);
        when(documents.findSimilar(any(), any())).thenReturn(List.of(other));
        UploadRequest r = upload("SOP");
        MockMultipartFile f = new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[]{1});
        assertThatThrownBy(() -> service.upload(f, null, r)).hasMessageContaining("already exists: DOC-1 v1.0");
        r.setAllowDuplicate(true);
        assertThat(service.upload(f, null, r).getStatus()).isEqualTo(DocumentStatus.DRAFT);
    }

    @Test
    void aClosedVersionLeadsToTheCurrentOne() {
        Document old = doc("1.0", DocumentStatus.SUPERSEDED);
        Document live = doc("1.1", DocumentStatus.EFFECTIVE);
        assertThat(service.getById(old.getId()).getCurrentId()).isEqualTo(live.getId());
        assertThat(service.getById(live.getId()).getCurrentId()).isNull();
    }

    @Test
    void openActionsOfAChangeHoldTheVersionBack() {
        Document d = doc("1.1", DocumentStatus.APPROVED);
        when(changes.releaseProblem(d)).thenReturn("Train the operators first.");
        assertThatThrownBy(() -> service.publish(d.getId(), new PublishRequest())).hasMessageContaining("Train the operators");
        when(changes.releaseProblem(d)).thenReturn(null);
        service.publish(d.getId(), new PublishRequest());
        verify(changes).wentLive(d);
    }

    @Test
    void anEmergencyReleaseIsApprovedAfterwardsBySomeoneElse() {
        Document old = doc("1.0", DocumentStatus.EFFECTIVE), d = doc("1.1", DocumentStatus.DRAFT);
        EmergencyRequest why = new EmergencyRequest("Wrong dose in step 4", null);
        assertThatThrownBy(() -> service.releaseInEmergency(d.getId(), why)).hasMessageContaining("someone else");
        as(APPROVER);
        service.releaseInEmergency(d.getId(), why);
        assertThat(d.isEffective()).isTrue();
        assertThat(old.getStatus()).isEqualTo(DocumentStatus.SUPERSEDED);
        assertThatThrownBy(() -> service.checkEmergency(d.getId(), new EmergencyCheck(true, null))).hasMessageContaining("someone else");
        as(SECOND);
        assertThatThrownBy(() -> service.checkEmergency(d.getId(), new EmergencyCheck(false, " "))).hasMessageContaining("what needs to change");
        service.checkEmergency(d.getId(), new EmergencyCheck(false, "Step 5 is wrong too"));
        assertThat(d.getStatus()).isEqualTo(DocumentStatus.REJECTED);
        assertThat(d.needsEmergencyCheck()).isFalse();
    }

    @Test
    void aReviewCanAskForAChange() {
        Document d = doc("1.0", DocumentStatus.EFFECTIVE);
        when(changes.raise(any(), any(), any(), any(), any())).thenReturn(com.qms.module.dms.change.ChangeRequest.builder().number("DCR-1").build());
        ReviewRequest r = new ReviewRequest();
        r.setComments("Step 3 is outdated");
        assertThatThrownBy(() -> service.review(d.getId(), r)).hasMessageContaining("Next review date");
        r.setOutcome(DocumentReview.Outcome.CHANGE);
        service.review(d.getId(), r);
        verify(changes).raise(eq(com.qms.module.dms.change.ChangeRequest.Kind.CHANGE), eq(d), any(), contains("Step 3"), any());
        assertThat(d.getReviewDate()).isAfter(LocalDate.now().plusDays(80));
    }

    private static final String WORD = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private Document word(String version, DocumentStatus status) {
        Document d = doc(version, status);
        d.setMimeType(WORD);
        d.setOriginalFilename("a.docx");
        return d;
    }

    private static MockMultipartFile file(String name) { return new MockMultipartFile("file", name, null, new byte[]{1}); }

    @Test
    void aWordFileNeedsItsPdfBeforeTheReview() {
        Document d = word("1.0", DocumentStatus.DRAFT);
        assertThat(service.getById(d.getId()).getMissingDetails()).contains("a PDF of the file");
        assertThat(service.getById(d.getId()).getActions()).contains("pdf").doesNotContain("view", "source");
        assertThatThrownBy(() -> service.submit(d.getId(), to())).hasMessageContaining("Add a PDF");
        when(validator.validateAndDetectMimeType(any())).thenReturn(WORD);
        assertThatThrownBy(() -> service.addPdf(d.getId(), file("b.docx"))).hasMessageContaining("is no PDF");

        when(validator.validateAndDetectMimeType(any())).thenReturn("application/pdf");
        when(storage.store(any(), any(), any())).thenReturn("k2", "k3");
        DocumentResponse r = service.addPdf(d.getId(), file("a.pdf"));
        assertThat(r.getActions()).contains("pdf", "view", "source");
        assertThat(List.of(d.getStorageKey(), d.getSourceStorageKey(), d.getSourceFilename())).containsExactly("k2", "k", "a.docx");
        service.addPdf(d.getId(), file("better.pdf"));   // the source stays the Word file
        assertThat(List.of(d.getStorageKey(), d.getSourceStorageKey())).containsExactly("k3", "k");
        assertThat(service.submit(d.getId(), to()).getStatus()).isEqualTo(DocumentStatus.UNDER_REVIEW);
        assertThatThrownBy(() -> service.addPdf(d.getId(), file("late.pdf"))).hasMessageContaining("Only a draft");
    }

    @Test
    void wordAndPdfCanComeTogether() {
        when(validator.validateAndDetectMimeType(any())).thenReturn(WORD, "application/pdf");
        when(storage.store(any(), any(), any())).thenReturn("word", "pdf");
        DocumentResponse r = service.upload(file("a.docx"), file("a.pdf"), upload("SOP"));
        assertThat(List.of(r.getOriginalFilename(), r.getSourceFilename())).containsExactly("a.pdf", "a.docx");
        assertThat(r.isNeedsPdf()).isFalse();
        when(validator.validateAndDetectMimeType(any())).thenReturn("application/pdf");
        assertThatThrownBy(() -> service.upload(file("a.pdf"), file("b.pdf"), upload("SOP"))).hasMessageContaining("a PDF already");
    }

    @Test
    void nothingBecomesEffectiveWithoutAUsablePdf() {
        Document old = word("1.0", DocumentStatus.APPROVED);
        assertThatThrownBy(() -> service.publish(old.getId(), new PublishRequest())).hasMessageContaining("has no PDF");
        Document draft = word("1.1", DocumentStatus.DRAFT), locked = doc("1.2", DocumentStatus.DRAFT);
        when(files.cannotBeMarked(locked)).thenReturn(true);
        assertThatThrownBy(() -> service.submit(locked.getId(), to())).hasMessageContaining("protected");
        as(APPROVER);
        assertThatThrownBy(() -> service.releaseInEmergency(draft.getId(), new EmergencyRequest("Urgent", null))).hasMessageContaining("Add a PDF");
    }

    @Test
    void theSourceFileIsForWriters() {
        Document d = word("1.0", DocumentStatus.EFFECTIVE);
        d.takePdf("k2", "a.pdf", "application/pdf", 1, null);
        when(files.source(d)).thenReturn("word".getBytes());
        var res = service.download(d.getId(), DocumentDownloadLog.Kind.SOURCE, null);
        assertThat(new String(res.getBody())).isEqualTo("word");
        assertThat(res.getHeaders().getFirst("X-Download-Log-Id")).isNull();
        as(SECOND);
        lacks(DmsAction.UPDATE, DmsAction.DOWNLOAD_ORIGINAL);
        assertThatThrownBy(() -> service.download(d.getId(), DocumentDownloadLog.Kind.SOURCE, null)).hasMessageContaining("permission");
        assertThat(service.getById(d.getId()).getActions()).doesNotContain("source");
    }

    @Test
    void anOldVersionSaysThatItIsOld() {
        Document d = doc("1.0", DocumentStatus.SUPERSEDED), w = word("0.9", DocumentStatus.OBSOLETE);
        when(files.closed(eq(d), any())).thenReturn("old".getBytes());
        var res = service.downloadArchived(d.getId(), "Inspection", null);
        assertThat(new String(res.getBody())).isEqualTo("old");
        assertThat(res.getHeaders().getContentDisposition().getFilename()).isEqualTo("DOC-1_v1.0_SUPERSEDED.pdf");
        assertThat(service.downloadArchived(w.getId(), "Inspection", null).getHeaders().getContentDisposition().getFilename()).isEqualTo("OBSOLETE_a.docx");
        when(files.closed(eq(d), any())).thenThrow(com.qms.common.exception.AppException.badRequest("locked"));
        assertThat(service.downloadArchived(d.getId(), "Inspection", null).getHeaders().getContentDisposition().getFilename()).isEqualTo("SUPERSEDED_a.pdf");
    }

    @Test
    void approversOneAfterAnotherAreAskedInTheirOrder() {
        type.setInOrder(true);
        long id = doc("1.0", DocumentStatus.DRAFT).getId();
        assertThatThrownBy(() -> service.submit(id, to())).hasMessageContaining("in the order");
        service.submit(id, to(SECOND, APPROVER));
        as(APPROVER);
        assertThatThrownBy(() -> service.approve(id, new ApprovalRequest())).hasMessageContaining("not your turn");
        as(SECOND);
        service.approve(id, new ApprovalRequest());
        assertThat(db.get(0).getStatus()).isEqualTo(DocumentStatus.UNDER_REVIEW);
        assertThat(events).anySatisfy(e -> { assertThat(e.kind()).isEqualTo(DocumentEvent.Kind.ASKED_TO_APPROVE); assertThat(e.people()).containsExactly(APPROVER); });
        as(APPROVER);
        service.approve(id, new ApprovalRequest());
        assertThat(db.get(0).getStatus()).isEqualTo(DocumentStatus.APPROVED);
    }

    @Test
    void theOrderCanBeChangedWhileInReview() {
        type.setInOrder(true);
        long id = doc("1.0", DocumentStatus.DRAFT).getId();
        service.submit(id, to(SECOND, APPROVER));
        events.clear();
        service.changeApprovers(id, to(APPROVER, SECOND));
        assertThat(events).singleElement().satisfies(e -> assertThat(e.people()).containsExactly(APPROVER));
        as(APPROVER);
        service.approve(id, new ApprovalRequest());
    }

    @Test
    void aTypeCanNeedSeveralApprovals() {
        type.setApproversNeeded(2);
        long id = doc("1.0", DocumentStatus.DRAFT).getId();
        assertThatThrownBy(() -> service.submit(id, to(SECOND))).hasMessageContaining("at least 2");
        service.submit(id, to());
        as(APPROVER);
        service.approve(id, new ApprovalRequest());
        assertThat(db.get(0).getStatus()).isEqualTo(DocumentStatus.UNDER_REVIEW);
        type.setApproversNeeded(1);   // a later setting does not change what this version needs
        assertThatThrownBy(() -> service.approve(id, new ApprovalRequest())).hasMessageContaining("already");
        as(SECOND);
        service.approve(id, new ApprovalRequest());
        assertThat(db.get(0).getStatus()).isEqualTo(DocumentStatus.APPROVED);
        type.setApproversNeeded(3);
        as(AUTHOR);
        db.clear();
        long other = doc("1.0", DocumentStatus.DRAFT).getId();
        assertThatThrownBy(() -> service.submit(other, to())).hasMessageContaining("needs 3 approvals");
    }
}
