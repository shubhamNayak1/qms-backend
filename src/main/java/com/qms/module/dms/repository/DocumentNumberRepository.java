package com.qms.module.dms.repository;

import com.qms.module.dms.entity.DocumentNumber;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface DocumentNumberRepository extends JpaRepository<DocumentNumber, String> {
    List<DocumentNumber> findAllByOrderByReservedAtDesc();
    @Query("SELECT n.number FROM DocumentNumber n WHERE n.number LIKE CONCAT(:start, '%')")
    List<String> findNumbersStartingWith(String start);
}
