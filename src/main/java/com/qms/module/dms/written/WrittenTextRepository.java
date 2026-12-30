package com.qms.module.dms.written;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface WrittenTextRepository extends JpaRepository<WrittenText, Long> {
    Optional<WrittenText> findFirstByDocumentIdOrderByRevisionDesc(Long documentId);
}
