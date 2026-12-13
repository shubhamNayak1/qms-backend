package com.qms.module.qms.equipment.repository;

import com.qms.module.qms.equipment.entity.Equipment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EquipmentRepository extends JpaRepository<Equipment, Long> {
    List<Equipment> findAllByIsDeletedFalseOrderByEquipmentTagAsc();
    Optional<Equipment> findByIdAndIsDeletedFalse(Long id);
    Optional<Equipment> findByEquipmentTagAndIsDeletedFalse(String tag);
}
