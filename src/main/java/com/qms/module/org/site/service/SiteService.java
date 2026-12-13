package com.qms.module.org.site.service;

import com.qms.common.exception.AppException;
import com.qms.module.org.site.entity.Site;
import com.qms.module.org.site.entity.UserSite;
import com.qms.module.org.site.repository.SiteRepository;
import com.qms.module.org.site.repository.UserSiteRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Phase 3 Block #12 — multi-site registry + visibility resolver.
 *
 * visibleSiteIdsFor(userId) returns every site the user may see:
 *   - the user's primary_site_id (resolved by the caller + passed in)
 *   - plus every site in user_sites, regardless of scope
 * This is what the cross-site reporting filters consume.
 *
 * Explicit bean name — the earlier {@code com.qms.module.org.service.SiteService}
 * from commit 69a1a60 would otherwise register under the same default
 * name ("siteService") and Spring fails context refresh with a
 * ConflictingBeanDefinitionException. Each service has its own
 * controller + tests that wire by type, so renaming the bean is safe.
 */
@Service("multiSiteService")
@RequiredArgsConstructor
public class SiteService {

    private final SiteRepository     siteRepo;
    private final UserSiteRepository userSiteRepo;

    @Transactional(readOnly = true)
    public List<Site> list() {
        return siteRepo.findAllByIsDeletedFalseOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public Site get(Long id) {
        return siteRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Site", id));
    }

    @Transactional(readOnly = true)
    public Optional<Site> defaultSite() {
        return siteRepo.findFirstByIsDefaultTrueAndIsDeletedFalse();
    }

    @Transactional
    public Site save(Site req) {
        Site row = req.getId() == null ? new Site() : get(req.getId());
        if (row.getId() == null) {
            if (req.getSiteCode() == null || req.getName() == null) {
                throw AppException.badRequest("siteCode and name are required.");
            }
            if (siteRepo.findBySiteCodeAndIsDeletedFalse(req.getSiteCode()).isPresent()) {
                throw AppException.badRequest("Site code already exists: " + req.getSiteCode());
            }
            row.setSiteCode(req.getSiteCode());
        }
        row.setName(req.getName());
        row.setAddress(req.getAddress());
        row.setCountry(req.getCountry());
        row.setTimezone(req.getTimezone());
        row.setDefault(req.isDefault());
        return siteRepo.save(row);
    }

    @Transactional
    public UserSite grant(Long userId, Long siteId, UserSite.Scope scope) {
        get(siteId);
        UserSite us = userSiteRepo.findAllByUserIdAndIsDeletedFalse(userId).stream()
                .filter(x -> x.getSiteId().equals(siteId))
                .findFirst()
                .orElseGet(UserSite::new);
        us.setUserId(userId);
        us.setSiteId(siteId);
        us.setScope(scope == null ? UserSite.Scope.READ : scope);
        return userSiteRepo.save(us);
    }

    @Transactional
    public void revoke(Long userId, Long siteId) {
        userSiteRepo.findAllByUserIdAndIsDeletedFalse(userId).stream()
                .filter(us -> us.getSiteId().equals(siteId))
                .forEach(us -> { us.setIsDeleted(true); userSiteRepo.save(us); });
    }

    @Transactional(readOnly = true)
    public List<UserSite> sitesFor(Long userId) {
        return userSiteRepo.findAllByUserIdAndIsDeletedFalse(userId);
    }

    /**
     * Union of a user's primary site and every site in user_sites.
     * Callers pass the user's primary site id (looked up on the User
     * entity) because we don't want this module to pull in the user
     * aggregate.
     */
    @Transactional(readOnly = true)
    public Set<Long> visibleSiteIds(Long userId, Long primarySiteId) {
        Set<Long> out = userSiteRepo.findAllByUserIdAndIsDeletedFalse(userId).stream()
                .map(UserSite::getSiteId)
                .collect(Collectors.toSet());
        if (primarySiteId != null) out.add(primarySiteId);
        return out;
    }
}
