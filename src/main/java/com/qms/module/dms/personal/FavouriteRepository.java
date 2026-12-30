package com.qms.module.dms.personal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FavouriteRepository extends JpaRepository<Favourite, Long> {
    Optional<Favourite> findByUserIdAndDocNumber(Long userId, String docNumber);
    boolean existsByUserIdAndDocNumberAndActiveTrue(Long userId, String docNumber);
}
