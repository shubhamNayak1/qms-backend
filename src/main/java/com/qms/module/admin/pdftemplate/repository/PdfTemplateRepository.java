package com.qms.module.admin.pdftemplate.repository;

import com.qms.module.admin.pdftemplate.entity.PdfTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PdfTemplateRepository extends JpaRepository<PdfTemplate, Long> {
    List<PdfTemplate> findAllByIsDeletedFalseOrderByModuleAsc();
    Optional<PdfTemplate> findByModuleAndIsDeletedFalse(String module);
    /** Any row for the module, deleted or not (module is unique in the table). */
    Optional<PdfTemplate> findFirstByModule(String module);
}
