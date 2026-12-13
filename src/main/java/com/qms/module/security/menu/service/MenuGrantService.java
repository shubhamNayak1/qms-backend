package com.qms.module.security.menu.service;

import com.qms.common.exception.AppException;
import com.qms.module.security.menu.entity.MenuGrant;
import com.qms.module.security.menu.entity.MenuGrant.GrantType;
import com.qms.module.security.menu.repository.MenuGrantRepository;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Phase 4 Stage 4 Block #4 — Menu gating resolver.
 *
 * {@link #visibleMenusFor(Long)} is the only call the frontend makes;
 * everything else is admin CRUD.
 *
 * Resolution semantics:
 *   1. Collect every grant for (ROLE in user.roles) ∪ (USER = user.id) ∪
 *      (SITE = user.primarySiteId).
 *   2. If any USER-scoped grant with visible=false exists for a menu_key,
 *      it is hidden. (Explicit user-level deny.)
 *   3. Otherwise, the menu is visible if any matching row has visible=true.
 */
@Service
@RequiredArgsConstructor
public class MenuGrantService {

    private final MenuGrantRepository repo;
    private final UserRepository      users;

    @Transactional(readOnly = true)
    public List<MenuGrant> listAll() {
        return repo.findAllByIsDeletedFalseOrderByMenuKeyAsc();
    }

    @Transactional(readOnly = true)
    public MenuGrant get(Long id) {
        return repo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("MenuGrant", id));
    }

    @Transactional
    public MenuGrant save(MenuGrant req) {
        if (req.getMenuKey() == null || req.getGrantType() == null || req.getTargetId() == null) {
            throw AppException.badRequest("menuKey, grantType and targetId are required.");
        }
        MenuGrant row = repo
                .findByMenuKeyAndGrantTypeAndTargetIdAndIsDeletedFalse(
                        req.getMenuKey(), req.getGrantType(), req.getTargetId())
                .orElseGet(MenuGrant::new);
        row.setMenuKey(req.getMenuKey());
        row.setGrantType(req.getGrantType());
        row.setTargetId(req.getTargetId());
        row.setVisible(req.isVisible());
        return repo.save(row);
    }

    @Transactional
    public void softDelete(Long id) {
        MenuGrant row = get(id);
        row.setDeleted(true);
        repo.save(row);
    }

    /** Menu keys visible to the given user. */
    @Transactional(readOnly = true)
    public Set<String> visibleMenusFor(Long userId) {
        User u = users.findById(userId)
                .orElseThrow(() -> AppException.notFound("User", userId));

        List<Long> roleIds = u.getRoles().stream().map(Role::getId).toList();
        List<Long> siteIds = u.getPrimarySiteId() == null
                ? List.of() : List.of(u.getPrimarySiteId());

        List<MenuGrant> roleGrants = roleIds.isEmpty()
                ? List.of()
                : repo.findAllByGrantTypeAndTargetIdInAndIsDeletedFalse(GrantType.ROLE, roleIds);
        List<MenuGrant> userGrants =
                repo.findAllByGrantTypeAndTargetIdInAndIsDeletedFalse(GrantType.USER, List.of(userId));
        List<MenuGrant> siteGrants = siteIds.isEmpty()
                ? List.of()
                : repo.findAllByGrantTypeAndTargetIdInAndIsDeletedFalse(GrantType.SITE, siteIds);

        // User-level explicit deny wins.
        Set<String> deny = userGrants.stream()
                .filter(g -> !g.isVisible())
                .map(MenuGrant::getMenuKey)
                .collect(Collectors.toSet());

        Set<String> allow = new HashSet<>();
        for (List<MenuGrant> src : List.of(roleGrants, userGrants, siteGrants)) {
            for (MenuGrant g : src) {
                if (g.isVisible()) allow.add(g.getMenuKey());
            }
        }
        allow.removeAll(deny);
        return allow;
    }
}
