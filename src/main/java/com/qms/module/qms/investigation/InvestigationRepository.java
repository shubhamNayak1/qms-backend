package com.qms.module.qms.investigation;

import com.qms.common.enums.QmsRecordType;
import org.springframework.data.jpa.repository.JpaRepository;

import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface InvestigationRepository extends JpaRepository<Investigation, Long> {
    @Query("SELECT COUNT(i) > 0 FROM Investigation i JOIN i.memberIds m WHERE i.recordType = :type AND i.recordId = :recordId AND m = :userId")
    boolean isMember(QmsRecordType type, Long recordId, Long userId);

    @Query("SELECT i FROM Investigation i JOIN i.memberIds m WHERE m = :userId AND i.completedAt IS NULL")
    List<Investigation> findOpenFor(Long userId);

    Optional<Investigation> findByRecordTypeAndRecordId(QmsRecordType type, Long recordId);
}
