package com.qms.module.qms.equipment.repository;

import com.qms.module.qms.equipment.entity.EquipmentEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface EquipmentEventRepository extends JpaRepository<EquipmentEvent, Long> {
    List<EquipmentEvent> findAllByEquipmentIdAndIsDeletedFalseOrderByPerformedAtDesc(Long equipmentId);
}
