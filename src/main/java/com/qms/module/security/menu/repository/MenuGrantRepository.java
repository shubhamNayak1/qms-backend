package com.qms.module.security.menu.repository;

import com.qms.module.security.menu.entity.MenuGrant;
import com.qms.module.security.menu.entity.MenuGrant.GrantType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MenuGrantRepository extends JpaRepository<MenuGrant, Long> {

    Optional<MenuGrant> findByIdAndIsDeletedFalse(Long id);

    List<MenuGrant> findAllByIsDeletedFalseOrderByMenuKeyAsc();

    List<MenuGrant> findAllByGrantTypeAndTargetIdInAndIsDeletedFalse(
            GrantType grantType, List<Long> targetIds);

    Optional<MenuGrant> findByMenuKeyAndGrantTypeAndTargetIdAndIsDeletedFalse(
            String menuKey, GrantType grantType, Long targetId);
}
