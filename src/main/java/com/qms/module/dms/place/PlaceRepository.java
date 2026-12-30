package com.qms.module.dms.place;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PlaceRepository extends JpaRepository<Place, Long> {
    List<Place> findAllByOrderByNameAsc();
    Optional<Place> findByCode(String code);
    Optional<Place> findByNameIgnoreCase(String name);
}
