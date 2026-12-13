package com.qms.module.qms.changecontrol.taxonomy.repository;

import com.qms.module.qms.changecontrol.taxonomy.entity.CcSubtype;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CcSubtypeRepository extends JpaRepository<CcSubtype, String> {

    List<CcSubtype> findAllByActiveTrueOrderBySortOrderAscDisplayNameAsc();

    List<CcSubtype> findAllByQualitySystemCodeAndActiveTrueOrderBySortOrderAscDisplayNameAsc(
            String qualitySystemCode);
}
