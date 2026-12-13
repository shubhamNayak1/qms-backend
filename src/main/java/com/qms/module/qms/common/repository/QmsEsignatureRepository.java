package com.qms.module.qms.common.repository;

import com.qms.module.qms.common.entity.QmsEsignature;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface QmsEsignatureRepository extends JpaRepository<QmsEsignature, Long> {

    List<QmsEsignature> findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderBySignedAtDesc(
            String recordType, Long recordId);
}
