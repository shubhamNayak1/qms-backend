package com.qms.module.dms.text;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface DocumentTextRepository extends JpaRepository<DocumentText, Long> {

    /** Files nobody has looked into yet, newest first. */
    @Query(value = """
            SELECT d.id FROM dms_documents d LEFT JOIN dms_texts t ON t.document_id = d.id
            WHERE d.storage_key IS NOT NULL AND t.document_id IS NULL AND d.is_deleted = FALSE
            ORDER BY d.id DESC LIMIT :max""", nativeQuery = true)
    List<Long> findWaiting(@Param("max") int max);

    @Query(value = "SELECT document_id FROM dms_texts WHERE words @@ to_tsquery('simple', :query)", nativeQuery = true)
    List<Long> findContaining(@Param("query") String query);
}
