package com.qms.module.dms.type;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DocumentTypeRepository extends JpaRepository<DocumentType, String> {
    List<DocumentType> findAllByOrderByNameAsc();
}
