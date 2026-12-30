package com.qms.module.dms.change;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ChangeItemRepository extends JpaRepository<ChangeItem, Long> {
    List<ChangeItem> findByRequestIdOrderByIdAsc(Long requestId);
    List<ChangeItem> findByRequestIdInOrderByIdAsc(Collection<Long> requestIds);
}
