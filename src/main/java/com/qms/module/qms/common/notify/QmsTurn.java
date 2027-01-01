package com.qms.module.qms.common.notify;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.module.qms.common.entity.QmsRecord;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * It is somebody else's turn on a record.
 *
 * @param actor      user name of whoever caused it
 * @param record     the record that moved, or null when only its department work changed
 * @param previous   the status it came from, or null when it did not move
 * @param department for {@link Who#DEPARTMENT}: the one that was asked
 */
public record QmsTurn(QmsRecord record, QmsRecordType type, Long id, QmsStatus previous, String actor, Who who, Long department) {

    public enum Who {
        /** Everyone who may take the next step. */ NEXT,
        /** Only the department that was asked. */ DEPARTMENT,
        /** The person who checks the files of the departments. */ FILE_CHECKER,
        /** Everyone, but only once no department owes anything any more. */ NEXT_WHEN_DONE
    }

    public static QmsTurn moved(QmsRecord r, QmsStatus previous, String actor) {
        return new QmsTurn(r, r.getRecordType(), r.getId(), previous, actor, Who.NEXT, null);
    }

    public static QmsTurn departments(QmsRecordType type, Long id, Who who, Long department) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return new QmsTurn(null, type, id, null, auth == null ? null : auth.getName(), who, department);
    }
}
