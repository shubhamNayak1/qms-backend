package com.qms.module.dms.repository;

import com.qms.module.dms.entity.DocNumberConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface DocNumberConfigRepository extends JpaRepository<DocNumberConfig, Long> {

    Optional<DocNumberConfig> findByCategory(String category);
}
