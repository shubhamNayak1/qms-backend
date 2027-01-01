package com.qms.module.dms.reading;

import com.qms.module.dms.access.EarlyReaders;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Set;

/** People on the reading list open an approved version before it is in use. */
@Component
@RequiredArgsConstructor
class ListReaders implements EarlyReaders {
    private final ReadingRepository readings;

    @Override
    public Set<Long> documentsFor(Long userId) { return readings.findApprovedDocumentsOf(userId); }
}
