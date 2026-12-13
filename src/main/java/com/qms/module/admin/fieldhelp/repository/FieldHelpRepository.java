package com.qms.module.admin.fieldhelp.repository;

import com.qms.module.admin.fieldhelp.entity.FieldHelp;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FieldHelpRepository extends JpaRepository<FieldHelp, Long> {

    List<FieldHelp> findAllByIsDeletedFalseOrderByModuleAscSortOrderAscFieldKeyAsc();

    List<FieldHelp> findAllByModuleAndIsDeletedFalseAndEnabledTrueOrderBySortOrderAsc(String module);

    Optional<FieldHelp> findByModuleAndFieldKeyAndIsDeletedFalse(String module, String fieldKey);
}
