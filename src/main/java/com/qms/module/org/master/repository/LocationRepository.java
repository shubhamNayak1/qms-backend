package com.qms.module.org.master.repository;

import com.qms.module.org.master.entity.Location;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface LocationRepository extends JpaRepository<Location, Long> {
    List<Location> findAllByIsDeletedFalseOrderByNameAsc();
    List<Location> findAllBySiteIdAndIsDeletedFalseOrderByNameAsc(Long siteId);
    Optional<Location> findByIdAndIsDeletedFalse(Long id);
    Optional<Location> findByCodeAndIsDeletedFalse(String code);
}
