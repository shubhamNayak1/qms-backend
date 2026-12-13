package com.qms.module.admin.fieldvisibility.repository;

import com.qms.module.admin.fieldvisibility.entity.FieldVisibility;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface FieldVisibilityRepository extends JpaRepository<FieldVisibility, Long> {
    List<FieldVisibility> findAllByRecordTypeAndIsDeletedFalse(String recordType);
    List<FieldVisibility> findAllByRecordTypeAndRoleNameInAndIsDeletedFalse(String recordType, Collection<String> roleNames);
    Optional<FieldVisibility> findByRecordTypeAndFieldKeyAndRoleNameAndIsDeletedFalse(
            String recordType, String fieldKey, String roleName);
    Optional<FieldVisibility> findByIdAndIsDeletedFalse(Long id);
}
