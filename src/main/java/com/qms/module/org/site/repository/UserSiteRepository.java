package com.qms.module.org.site.repository;

import com.qms.module.org.site.entity.UserSite;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface UserSiteRepository extends JpaRepository<UserSite, Long> {
    List<UserSite> findAllByUserIdAndIsDeletedFalse(Long userId);
    List<UserSite> findAllBySiteIdAndIsDeletedFalse(Long siteId);
    void deleteByUserIdAndSiteId(Long userId, Long siteId);
}
