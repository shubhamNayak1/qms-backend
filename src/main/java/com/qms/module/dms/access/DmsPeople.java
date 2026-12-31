package com.qms.module.dms.access;

import com.qms.module.dms.dto.response.PersonResponse;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import com.qms.security.EffectivePermissions;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.qms.module.user.delegation.entity.UserDelegation;
import com.qms.module.user.delegation.repository.UserDelegationRepository;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Active people who can own, approve or publish documents. */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DmsPeople {

    private final UserRepository       users;
    private final EffectivePermissions permissions;
    private final UserDelegationRepository delegations;

    public List<User> active() {
        return users.findAllByIsSystemFalseAndIsDeletedFalse().stream()
                .filter(u -> Boolean.TRUE.equals(u.getIsActive()))
                .sorted(Comparator.comparing(DmsPeople::nameOf, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public List<User> allowedTo(DmsAction action) {
        return active().stream().filter(u -> permissions.of(u).contains(action.permission())).toList();
    }

    public Optional<User> findActive(Long id) {
        return id == null ? Optional.empty()
                : users.findByIdAndIsDeletedFalse(id).filter(u -> Boolean.TRUE.equals(u.getIsActive()) && !Boolean.TRUE.equals(u.getIsSystem()));
    }

    /** Everyone this person decides for right now: themselves, and people who delegated their approvals to them. */
    public Set<Long> actingFor(Long me) {
        if (me == null) return Set.of();
        Set<Long> all = new LinkedHashSet<>(List.of(me));
        delegations.findAllByDelegateIdAndIsDeletedFalseOrderByStartAtDesc(me).stream().filter(UserDelegation::coversApprovalsNow)
                .map(UserDelegation::getGrantorId).forEach(all::add);
        return all;
    }

    /** These people, with everyone who stands in for them right now. */
    public Set<Long> withStandIns(Collection<Long> ids) {
        Set<Long> all = new LinkedHashSet<>(ids);
        for (Long id : ids) {
            delegations.findAllByGrantorIdAndIsDeletedFalseOrderByStartAtDesc(id).stream().filter(UserDelegation::coversApprovalsNow)
                    .map(UserDelegation::getDelegateId).forEach(all::add);
        }
        return all;
    }

    public static String nameOf(User u) {
        String full = u.getFullName();
        return full == null || full.isBlank() ? u.getUsername() : full;
    }

    public static PersonResponse toResponse(User u) {
        return new PersonResponse(u.getId(), nameOf(u), u.getUsername(), u.getDepartment());
    }
}
