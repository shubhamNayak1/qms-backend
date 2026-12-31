package com.qms.module.admin.pdftemplate;

import com.qms.common.product.Products;
import com.qms.module.admin.pdftemplate.entity.PdfTemplate;
import com.qms.module.admin.pdftemplate.repository.PdfTemplateRepository;
import com.qms.module.admin.pdftemplate.service.PdfTemplateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** DMS documents have their own header and footer, or the shared ones without who printed the page. */
class DocumentDesignTest {

    private final PdfTemplateRepository repo = mock(PdfTemplateRepository.class);
    private final PdfTemplateService service = new PdfTemplateService(repo, null, null, new Products("DMS,LMS,QMS"));
    private final PdfTemplate common = PdfTemplate.builder().module("COMMON").headerLeft("{company}").footerLeft("Confidential").footerCenter("Printed by {user}").build();
    private final PdfTemplate own = PdfTemplate.builder().module("DOCUMENTS").headerLeft("{record}").footerCenter("Seen by {user}").build();

    @BeforeEach void setUp() { when(repo.findByModuleAndIsDeletedFalse("COMMON")).thenReturn(Optional.of(common)); }

    @Test void anInstallationWithoutQualityManagementShowsItsOwnName() {
        common.setFooterLeft("Generated via Baseras QMS.");
        PdfTemplateService dms = new PdfTemplateService(repo, null, null, new Products("DMS"));
        assertThat(dms.resolve("COMMON").getFooterLeft()).isEqualTo("Generated via Baseras DMS.");
        assertThat(common.getFooterLeft()).as("the stored text stays").isEqualTo("Generated via Baseras QMS.");
        assertThat(service.resolve("COMMON").getFooterLeft()).isEqualTo("Generated via Baseras QMS.");
    }

    @Test void theSharedFooterDoesNotRepeatWhoPrintedIt() {
        assertThat(service.documentDesign().getHeaderLeft()).isEqualTo("{company}");
        assertThat(service.documentDesign().getFooterLeft()).isEqualTo("Confidential");
        assertThat(service.documentDesign().getFooterCenter()).isNull();
        assertThat(common.getFooterCenter()).as("the PDF templates stay as they are").isEqualTo("Printed by {user}");
    }

    @Test void theOwnDesignIsUsedAsItIsAndKeptWhenSwitchedOff() {
        when(repo.findByModuleAndIsDeletedFalse("DOCUMENTS")).thenReturn(Optional.of(own));
        assertThat(service.documentDesign().getFooterCenter()).isEqualTo("Seen by {user}");
        service.saveDocumentDesign(null);
        assertThat(own.getEnabled()).isFalse();
        assertThat(own.getHeaderLeft()).isEqualTo("{record}");
        assertThat(service.documentDesign().getHeaderLeft()).isEqualTo("{company}");
    }

    @Test void savingAnOwnDesignChangesOnlyTheDms() {
        common.setLogoData("data:image/png;base64,AAAA");
        when(repo.findFirstByModule(any())).thenReturn(Optional.empty());
        service.saveDocumentDesign(own);
        ArgumentCaptor<PdfTemplate> saved = ArgumentCaptor.forClass(PdfTemplate.class);
        verify(repo).save(saved.capture());
        assertThat(saved.getValue().getModule()).isEqualTo("DOCUMENTS");
        assertThat(saved.getValue().getHeaderLeft()).isEqualTo("{record}");
        assertThat(saved.getValue().getLogoData()).as("the logo is set for DMS as a whole").isNull();
    }
}
