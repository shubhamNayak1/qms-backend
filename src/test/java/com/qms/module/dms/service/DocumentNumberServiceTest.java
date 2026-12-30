package com.qms.module.dms.service;

import com.qms.module.dms.access.DmsAccess;
import com.qms.module.dms.entity.DocNumberConfig;
import com.qms.module.dms.repository.DocNumberConfigRepository;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.type.DocumentTypeRepository;
import com.qms.module.org.entity.Department;
import com.qms.module.org.entity.Site;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.org.repository.SiteRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DocumentNumberServiceTest {

    private final DocNumberConfigRepository configs = mock(DocNumberConfigRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final DocumentTypeRepository types = mock(DocumentTypeRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final SiteRepository sites = mock(SiteRepository.class);
    private final com.qms.module.dms.repository.DocumentNumberRepository reserved = mock(com.qms.module.dms.repository.DocumentNumberRepository.class);
    private final DocumentNumberService service = new DocumentNumberService(configs, documents, mock(DmsAccess.class), types, departments, sites, reserved);

    @Test
    void countsOnFromTheHighestNumberAndSkipsOthersWithTheSameStart() {
        when(configs.findByCategory("SOP")).thenReturn(Optional.of(DocNumberConfig.builder()
                .category("SOP").prefix("SOP-QA").datePattern("").sequenceWidth(3).separator("-").build()));
        when(documents.findDocNumbersStartingWith("SOP-QA-")).thenReturn(List.of("SOP-QA-007", "SOP-QA-010", "SOP-QA-OLD-99", "SOP-QA-202612-0400"));
        assertThat(service.next("SOP", null)).isEqualTo("SOP-QA-011");
    }

    @Test
    void withoutARuleTheUsualShapeIsUsed() {
        when(configs.findByCategory(any())).thenReturn(Optional.empty());
        assertThat(service.next("SOP", null)).matches("DOC-SOP-\\d{6}-0001");
    }

    @Test
    void refusesCharactersThatBreakAddressesAndFileNames() {
        when(types.existsById("SOP")).thenReturn(true);
        for (String bad : new String[]{"", "SOP/QA", "SOP QA", "-SOP", null}) {
            assertThatThrownBy(() -> service.save("SOP", bad, "yyyy", 4, "-", null, null)).hasMessageContaining("prefix");
        }
        assertThatThrownBy(() -> service.save("SOP", "SOP", "dd/MM", 4, "-", null, null)).hasMessageContaining("date format");
        assertThatThrownBy(() -> service.save("SOP", "SOP", "yyyy", 4, "/", null, null)).hasMessageContaining("separator");
    }

    @Test
    void aNumberCanContainTheSiteAndTheDepartment() {
        when(configs.findByCategory("SOP")).thenReturn(Optional.of(DocNumberConfig.builder()
                .category("SOP").prefix("SOP").datePattern("").sequenceWidth(3).withDepartment(true).withSite(true).build()));
        when(departments.findAllByIsDeletedFalseOrderByNameAsc()).thenReturn(List.of(Department.builder().name("Quality Assurance").code("QA").build()));
        when(sites.findFirstByIsDeletedFalseOrderByIdAsc()).thenReturn(Optional.of(Site.builder().code("BMP/01").build()));
        assertThat(service.next("SOP", "quality assurance")).isEqualTo("SOP-BMP01-QA-001");
        assertThatThrownBy(() -> service.next("SOP", null)).hasMessageContaining("Choose one of the departments");
    }

    @Test
    void reservedAndCancelledNumbersAreNotGivenOutAgain() {
        when(configs.findByCategory("SOP")).thenReturn(Optional.of(DocNumberConfig.builder()
                .category("SOP").prefix("SOP").datePattern("").sequenceWidth(3).separator("-").build()));
        when(documents.findDocNumbersStartingWith("SOP-")).thenReturn(List.of("SOP-004"));
        when(reserved.findNumbersStartingWith("SOP-")).thenReturn(List.of("SOP-006"));
        assertThat(service.next("SOP", null)).isEqualTo("SOP-007");
    }
}
