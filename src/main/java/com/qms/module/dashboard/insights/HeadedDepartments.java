package com.qms.module.dashboard.insights;

import com.qms.module.user.entity.User;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The departments a person is the head of. */
@Component
@RequiredArgsConstructor
public class HeadedDepartments {

    private final EntityManager em;

    public Set<Long> of(User u) {
        @SuppressWarnings("unchecked")
        List<Object> ids = em.createNativeQuery("SELECT id FROM departments WHERE hod_user_id = :u AND is_deleted = FALSE")
                .setParameter("u", u.getId()).getResultList();
        Set<Long> out = new HashSet<>();
        ids.forEach(o -> out.add(((Number) o).longValue()));
        return out;
    }
}
