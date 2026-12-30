package com.qms.module.dms.change;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface ChangeRequestRepository extends JpaRepository<ChangeRequest, Long> {
    List<ChangeRequest> findAllByOrderByIdDesc();
    List<ChangeRequest> findByStatusIn(Collection<ChangeRequest.Status> statuses);
    List<ChangeRequest> findByDocNumberOrderByIdDesc(String docNumber);
    List<ChangeRequest> findByStatusAndDeferredUntilLessThanEqual(ChangeRequest.Status status, java.time.LocalDate day);
    List<ChangeRequest> findByDocumentIdAndStatus(Long documentId, ChangeRequest.Status status);
    @Query("SELECT r.number FROM ChangeRequest r WHERE r.number LIKE CONCAT(:start, '%')")
    List<String> findNumbersStartingWith(String start);

    /** Two requests at once get two numbers: the second waits until the first is stored. */
    @org.springframework.data.jpa.repository.Query(value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtext('dms:change'))) x", nativeQuery = true)
    Integer waitForNumber();
}
