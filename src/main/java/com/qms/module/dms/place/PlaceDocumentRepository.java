package com.qms.module.dms.place;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PlaceDocumentRepository extends JpaRepository<PlaceDocument, Long> {
    List<PlaceDocument> findByEndedAtIsNullOrderByDocNumberAsc();
    List<PlaceDocument> findByPlaceIdAndEndedAtIsNullOrderByDocNumberAsc(Long placeId);
}
