package com.qms.module.dms.access;

import java.util.Set;

/** Who may read an approved version before its effective date, because they have to know it by then. */
public interface EarlyReaders {
    /** Ids of approved documents that are not effective yet and that this person was asked to read or learn. */
    Set<Long> documentsFor(Long userId);
}
