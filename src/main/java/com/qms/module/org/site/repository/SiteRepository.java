package com.qms.module.org.site.repository;

import com.qms.module.org.site.entity.Site;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SiteRepository extends JpaRepository<Site, Long> {
    List<Site> findAllByIsDeletedFalseOrderByNameAsc();
    Optional<Site> findByIdAndIsDeletedFalse(Long id);
    Optional<Site> findBySiteCodeAndIsDeletedFalse(String code);
    Optional<Site> findFirstByIsDefaultTrueAndIsDeletedFalse();
}
