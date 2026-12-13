package com.qms.module.admin.customfield.repository;

import com.qms.module.admin.customfield.entity.CustomFieldDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CustomFieldDefinitionRepository extends JpaRepository<CustomFieldDefinition, Long> {
    List<CustomFieldDefinition> findAllByIsDeletedFalseOrderByRecordTypeAscSortOrderAsc();
    List<CustomFieldDefinition> findAllByRecordTypeAndIsDeletedFalseOrderBySortOrderAsc(String recordType);
    List<CustomFieldDefinition> findAllByRecordTypeAndEnabledTrueAndIsDeletedFalseOrderBySortOrderAsc(String recordType);
    Optional<CustomFieldDefinition> findByRecordTypeAndFieldKeyAndIsDeletedFalse(String recordType, String fieldKey);
    Optional<CustomFieldDefinition> findByIdAndIsDeletedFalse(Long id);
}
