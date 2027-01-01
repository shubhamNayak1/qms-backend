package com.qms.module.qms.common.notify;

import com.qms.common.enums.QmsStatus;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.access.QmsActor;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import com.qms.security.EffectivePermissions;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Who a record waits for: the same rule that puts it on a person's bell (QmsActor.isNext). */
@Component
@RequiredArgsConstructor
public class QmsNextPeople {

    private final UserRepository       users;
    private final EffectivePermissions permissions;
    private final QmsAccess            access;

    /** Everyone who works here, with what they may do and what departments still owe; read once for many records. */
    public final class Crew {
        private final Map<User, QmsActor> people = new LinkedHashMap<>();
        private final QmsAccess.OpenWork open = access.openWork();

        private Crew() {
            for (User u : users.findAllByIsSystemFalseAndIsDeletedFalse()) {
                if (Boolean.TRUE.equals(u.getIsActive())) people.put(u, access.actorOf(u, permissions.of(u), false));
            }
        }

        public List<User> next(QmsRecord r) { return next(r, a -> true); }

        public List<User> next(QmsRecord r, Predicate<QmsActor> only) {
            return people.entrySet().stream().filter(e -> only.test(e.getValue()) && e.getValue().isNext(r.getRecordType(), r.getStatus(), r.getDepartmentId(),
                    r.getRaisedById(), open.commentsOn(r.getRecordType(), r.getId()), open.filesOn(r.getRecordType(), r.getId()))).map(Map.Entry::getKey).toList();
        }

        /** Everyone this is true of. */
        public List<User> who(Predicate<QmsActor> is) {
            return people.entrySet().stream().filter(e -> is.test(e.getValue())).map(Map.Entry::getKey).toList();
        }

        /** No department owes a comment, or a file, at this step. */
        public boolean departmentsDone(QmsRecord r) {
            return (r.getStatus() == QmsStatus.PENDING_DEPT_COMMENT ? open.commentsOn(r.getRecordType(), r.getId()) : open.filesOn(r.getRecordType(), r.getId())).isEmpty();
        }

        /** An active person, or null. */
        public User person(Long id) {
            return id == null ? null : people.keySet().stream().filter(u -> u.getId().equals(id)).findFirst().orElse(null);
        }
    }

    /** Call inside a transaction. */
    public Crew crew() { return new Crew(); }
}
