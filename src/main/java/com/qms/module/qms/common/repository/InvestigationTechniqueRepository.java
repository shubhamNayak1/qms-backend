package com.qms.module.qms.common.repository;

import com.qms.module.qms.common.entity.InvestigationTechnique;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface InvestigationTechniqueRepository extends JpaRepository<InvestigationTechnique, String> {

    List<InvestigationTechnique> findAllByActiveTrueOrderBySortOrderAsc();
}
