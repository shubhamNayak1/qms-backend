package com.qms.module.dms.change;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ChangeStepRepository extends JpaRepository<ChangeStep, Long> {
    List<ChangeStep> findByRequestIdOrderByIdAsc(Long requestId);
}
