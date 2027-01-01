package com.qms.module.lms.documents;

import com.qms.module.dms.access.EarlyReaders;
import com.qms.module.lms.repository.EnrollmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Set;

/** Trainees open the approved version their course teaches before it is in use. */
@Component
@RequiredArgsConstructor
public class CourseReaders implements EarlyReaders {
    private final EnrollmentRepository enrollments;

    @Override
    public Set<Long> documentsFor(Long userId) { return enrollments.findApprovedDocumentsOf(userId); }
}
