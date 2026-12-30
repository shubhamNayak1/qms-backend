package com.qms.module.dms.copy;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CopyEventRepository extends JpaRepository<CopyEvent, Long> {
    List<CopyEvent> findByCopyIdOrderByAtAscIdAsc(Long copyId);
}
