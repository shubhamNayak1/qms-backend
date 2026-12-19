package com.qms.module.dms.service;

import com.qms.module.dms.entity.Document;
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

    private static final Viewer SUPER_ADMIN = new Viewer(1L, true, true, Set.of());
    private static final Viewer QA_HEAD     = new Viewer(12L, false, true, Set.of("quality assurance", "qa"));
    private static final Viewer PROD_USER   = new Viewer(5L, false, false, Set.of("production", "prod"));
    private static final Viewer PKG_USER    = new Viewer(8L, false, false, Set.of("packaging", "pkg"));
    private static final Viewer DOC_OWNER   = new Viewer(OWNER, false, false, Set.of("packaging"));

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
}
