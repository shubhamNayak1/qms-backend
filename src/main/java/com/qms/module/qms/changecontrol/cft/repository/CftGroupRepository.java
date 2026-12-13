package com.qms.module.qms.changecontrol.cft.repository;

import com.qms.module.qms.changecontrol.cft.entity.CftGroup;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CftGroupRepository extends JpaRepository<CftGroup, String> {

    List<CftGroup> findAllByActiveTrueOrderBySortOrderAscNameAsc();
}
