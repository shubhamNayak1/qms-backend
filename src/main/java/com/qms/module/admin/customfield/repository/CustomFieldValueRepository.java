package com.qms.module.admin.customfield.repository;

import com.qms.module.admin.customfield.entity.CustomFieldValue;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CustomFieldValueRepository extends JpaRepository<CustomFieldValue, Long> {
    List<CustomFieldValue> findAllByRecordTypeAndRecordIdAndIsDeletedFalse(String recordType, Long recordId);
    Optional<CustomFieldValue> findByRecordTypeAndRecordIdAndFieldKeyAndIsDeletedFalse(
            String recordType, Long recordId, String fieldKey);
}
