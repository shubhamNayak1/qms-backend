package com.qms.module.dms.copy;

import com.qms.module.dms.enums.DocumentCopyType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DocumentCopyRepository extends JpaRepository<DocumentCopy, Long>, JpaSpecificationExecutor<DocumentCopy> {

    List<DocumentCopy> findByDocumentIdOrderByIdDesc(Long documentId);
    List<DocumentCopy> findByDocumentIdAndStatusIn(Long documentId, Collection<CopyStatus> statuses);
    List<DocumentCopy> findByCustodianIdOrderByIdDesc(Long userId);
    List<DocumentCopy> findByStatus(CopyStatus status);
    Optional<DocumentCopy> findByCheckCode(String checkCode);
    Optional<DocumentCopy> findFirstByReplacesId(Long copyId);

    /** Reference copies whose time is over. */
    List<DocumentCopy> findByStatusAndExpiresOnBefore(CopyStatus status, LocalDate day);

    @Query("SELECT COALESCE(MAX(c.sequenceNo), 0) FROM DocumentCopy c WHERE c.docNumber = :docNumber AND c.type = :type")
    int lastNumber(@Param("docNumber") String docNumber, @Param("type") DocumentCopyType type);

    /** Copies of one document are numbered one after the other, until the transaction ends. */
    @Query(value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtext('dms-copy:' || :docNumber))) x", nativeQuery = true)
    Integer lockNumbers(@Param("docNumber") String docNumber);
}
