package com.qms.module.qms.capa.ec.repository;

import com.qms.module.qms.capa.ec.entity.CapaEcAnswer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CapaEcAnswerRepository extends JpaRepository<CapaEcAnswer, Long> {

    List<CapaEcAnswer> findAllByAssessmentIdOrderByQuestionCodeAsc(Long assessmentId);

    Optional<CapaEcAnswer> findByAssessmentIdAndQuestionCode(Long assessmentId, String questionCode);
}
