package com.qms.module.qms.capa.ec.repository;

import com.qms.module.qms.capa.ec.entity.CapaEcQuestion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CapaEcQuestionRepository extends JpaRepository<CapaEcQuestion, String> {

    List<CapaEcQuestion> findAllByActiveTrueOrderBySortOrderAsc();
}
