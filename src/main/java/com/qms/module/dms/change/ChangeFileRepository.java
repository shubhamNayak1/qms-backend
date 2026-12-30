package com.qms.module.dms.change;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ChangeFileRepository extends JpaRepository<ChangeFile, Long> {
    List<ChangeFile> findByRequestIdOrderByIdAsc(Long requestId);
}
