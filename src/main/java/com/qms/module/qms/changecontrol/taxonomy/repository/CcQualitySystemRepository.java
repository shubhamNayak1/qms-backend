package com.qms.module.qms.changecontrol.taxonomy.repository;

import com.qms.module.qms.changecontrol.taxonomy.entity.CcQualitySystem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CcQualitySystemRepository extends JpaRepository<CcQualitySystem, String> {

    List<CcQualitySystem> findAllByActiveTrueOrderBySortOrderAscDisplayNameAsc();
}
