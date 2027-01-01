package com.qms.module.dms.service;

import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentApproval;
import com.qms.module.dms.enums.AccessLevel;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.dms.service.DocumentAccessService.Viewer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("DocumentAccessService.canRead")
class DocumentAccessServiceTest {

    private static final long OWNER = 50L;

    private static final Viewer SUPER_ADMIN = new Viewer(1L, true, true, true, true, Set.of());
    private static final Viewer QA_HEAD     = new Viewer(12L, false, true, true, true, Set.of("quality assurance", "qa"));
    private static final Viewer PROD_USER   = new Viewer(5L, false, true, false, false, Set.of("production", "prod"));
    private static final Viewer PKG_USER    = new Viewer(8L, false, true, false, false, Set.of("packaging", "pkg"));
    private static final Viewer DOC_OWNER   = new Viewer(OWNER, false, true, false, false, Set.of("packaging"));

    private static final Viewer APPROVER    = new Viewer(11L, false, true, false, true, Set.of("qa"));
    private static final Viewer NO_RIGHTS   = new Viewer(13L, false, false, false, false, Set.of("production"));

    private static Document doc(AccessLevel level, DocumentStatus status, String dept) {
        return Document.builder().accessLevel(level).status(status)
                .department(dept).ownerId(OWNER).authorId(OWNER).build();
    }

    @Test
    void publicEffectiveIsReadableByEveryone() {
        Document d = doc(AccessLevel.PUBLIC, DocumentStatus.EFFECTIVE, "Production");
        assertThat(DocumentAccessService.canRead(d, PKG_USER)).isTrue();
        assertThat(DocumentAccessService.canRead(d, PROD_USER)).isTrue();
    }

    @Test
    void nonManagersDoNotSeeDraftsOrReviewsTheyDidNotWrite() {
        for (DocumentStatus s : new DocumentStatus[]{DocumentStatus.DRAFT, DocumentStatus.UNDER_REVIEW,
                DocumentStatus.APPROVED, DocumentStatus.REJECTED}) {
            Document d = doc(AccessLevel.PUBLIC, s, "Production");
            assertThat(DocumentAccessService.canRead(d, PROD_USER)).as(s.name()).isFalse();
            assertThat(DocumentAccessService.canRead(d, QA_HEAD)).as(s.name()).isTrue();
            assertThat(DocumentAccessService.canRead(d, DOC_OWNER)).as(s.name()).isTrue();
        }
    }

    @Test
    void peopleWhoMustKnowAnApprovedVersionReadItBeforeItIsInUse() {
        Document d = doc(AccessLevel.RESTRICTED, DocumentStatus.APPROVED, "Production");
        d.setId(70L);
        assertThat(DocumentAccessService.canRead(d, new Viewer(5L, false, true, false, false, Set.of("production"), Set.of(70L)))).isTrue();
        assertThat(DocumentAccessService.canRead(d, new Viewer(5L, false, true, false, false, Set.of("production"), Set.of(71L)))).isFalse();
        assertThat(DocumentAccessService.canRead(d, new Viewer(8L, false, true, false, false, Set.of("packaging"), Set.of(70L)))).isFalse();
        d.setStatus(DocumentStatus.WITHDRAWN);
        assertThat(DocumentAccessService.canRead(d, new Viewer(5L, false, true, false, false, Set.of("production"), Set.of(70L)))).isFalse();
    }

    @Test
    void restrictedIsDepartmentOnlyForNonManagers() {
        Document d = doc(AccessLevel.RESTRICTED, DocumentStatus.EFFECTIVE, " Production ");
        assertThat(DocumentAccessService.canRead(d, PROD_USER)).isTrue();
        assertThat(DocumentAccessService.canRead(d, PKG_USER)).isFalse();
        assertThat(DocumentAccessService.canRead(d, QA_HEAD)).isTrue();
        assertThat(DocumentAccessService.canRead(doc(AccessLevel.RESTRICTED, DocumentStatus.EFFECTIVE, null), PROD_USER))
                .isFalse();
    }

    @Test
    void confidentialDraftHiddenFromTraineeVisibleToQaHead() {
        Document d = doc(AccessLevel.CONFIDENTIAL, DocumentStatus.DRAFT, "Production");
        assertThat(DocumentAccessService.canRead(d, PROD_USER)).isFalse();
        assertThat(DocumentAccessService.canRead(d, QA_HEAD)).isTrue();
        assertThat(DocumentAccessService.canRead(d, SUPER_ADMIN)).isTrue();
        // even effective, confidential stays with managers
        Document eff = doc(AccessLevel.CONFIDENTIAL, DocumentStatus.EFFECTIVE, "Production");
        assertThat(DocumentAccessService.canRead(eff, PROD_USER)).isFalse();
    }

    @Test
    void topSecretOnlySuperAdminOwnerAuthor() {
        Document d = doc(AccessLevel.TOP_SECRET, DocumentStatus.EFFECTIVE, "Production");
        assertThat(DocumentAccessService.canRead(d, SUPER_ADMIN)).isTrue();
        assertThat(DocumentAccessService.canRead(d, DOC_OWNER)).isTrue();
        assertThat(DocumentAccessService.canRead(d, QA_HEAD)).isFalse();
        assertThat(DocumentAccessService.canRead(d, PROD_USER)).isFalse();
    }

    @Test
    void approversSeeWhatWaitsForADecisionButNotDrafts() {
        assertThat(DocumentAccessService.canRead(doc(AccessLevel.CONFIDENTIAL, DocumentStatus.UNDER_REVIEW, "Production"), APPROVER)).isTrue();
        assertThat(DocumentAccessService.canRead(doc(AccessLevel.CONFIDENTIAL, DocumentStatus.APPROVED, "Production"), APPROVER)).isTrue();
        assertThat(DocumentAccessService.canRead(doc(AccessLevel.PUBLIC, DocumentStatus.DRAFT, "Production"), APPROVER)).isFalse();
        assertThat(DocumentAccessService.canRead(doc(AccessLevel.TOP_SECRET, DocumentStatus.UNDER_REVIEW, "Production"), APPROVER)).isFalse();
    }

    @Test
    void aChosenApproverReadsATopSecretDocumentUntilTheyAreReplaced() {
        Document d = doc(AccessLevel.TOP_SECRET, DocumentStatus.UNDER_REVIEW, "Production");
        DocumentApproval asked = DocumentApproval.builder().document(d).approverId(11L).decision(DocumentStatus.UNDER_REVIEW).build();
        d.getApprovals().add(asked);
        assertThat(DocumentAccessService.canRead(d, APPROVER)).isTrue();
        asked.setDecision(DocumentStatus.WITHDRAWN);
        assertThat(DocumentAccessService.canRead(d, APPROVER)).isFalse();
    }

    @Test
    void withoutViewDocumentsThereIsNoLibrary() {
        assertThat(DocumentAccessService.canRead(doc(AccessLevel.PUBLIC, DocumentStatus.EFFECTIVE, "Production"), NO_RIGHTS)).isFalse();
    }
}
