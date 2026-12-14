package com.qms.module.qms.common.repository;

import com.qms.module.qms.common.entity.RootCauseCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RootCauseCategoryRepository extends JpaRepository<RootCauseCategory, String> {

    /** Active catalogue, ordered by family then the family's own sort order. */
    List<RootCauseCategory> findAllByActiveTrueOrderByFamilyAscSortOrderAsc();
}
