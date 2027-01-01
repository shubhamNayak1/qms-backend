package com.qms.module.lms.documents;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.module.dms.event.DocumentEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.EnumSet;
import java.util.Set;

/**
 * Training on a new version starts when it is approved, so that people know it by its effective date.
 * Runs after the document is stored, so a problem here never holds up the document.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@PartOf({Product.LMS, Product.DMS})
public class DocumentTrainingListener {

    private static final Set<DocumentEvent.Kind> WATCHED = EnumSet.of(DocumentEvent.Kind.APPROVED, DocumentEvent.Kind.SCHEDULED, DocumentEvent.Kind.WITHDRAWN, DocumentEvent.Kind.EFFECTIVE);

    private final DocumentTrainingService training;

    @Async
    @TransactionalEventListener(fallbackExecution = true)
    public void on(DocumentEvent e) {
        if (!WATCHED.contains(e.kind())) return;
        for (Long programId : training.coursesWith(e.documentId())) {
            try {
                switch (e.kind()) {
                    case APPROVED -> { if (training.startsEarly(programId, e.documentId())) training.newVersion(programId, e.documentId()); }
                    case SCHEDULED -> training.dueBefore(programId, e.documentId());
                    case WITHDRAWN -> { if (training.uses(programId, e.documentId())) training.backToVersionInUse(programId, e.documentId()); }
                    default -> { if (!training.uses(programId, e.documentId())) training.newVersion(programId, e.documentId()); }
                }
            }
            catch (RuntimeException ex) { log.error("Course {} was not updated for document {}", programId, e.documentId(), ex); }
        }
    }
}
