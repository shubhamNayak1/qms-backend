package com.qms.module.lms.documents;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.module.dms.event.DocumentEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** Runs after the document is stored as effective, so a problem here never holds up the document. */
@Slf4j
@Component
@RequiredArgsConstructor
@PartOf({Product.LMS, Product.DMS})
public class DocumentTrainingListener {

    private final DocumentTrainingService training;

    @Async
    @TransactionalEventListener(fallbackExecution = true)
    public void on(DocumentEvent e) {
        if (e.kind() != DocumentEvent.Kind.EFFECTIVE) return;
        for (Long programId : training.coursesWith(e.documentId())) {
            try { training.newVersion(programId, e.documentId()); }
            catch (RuntimeException ex) { log.error("Course {} was not updated for document {}", programId, e.documentId(), ex); }
        }
    }
}
