package com.qms.module.qms.common.service;

import com.qms.common.exception.AppException;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.entity.QmsCcDocumentLink;
import com.qms.module.qms.common.repository.QmsCcDocumentLinkRepository;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Block #16 — manage CC ⇄ DMS document links.
 */
@Service
@RequiredArgsConstructor
public class CcDocumentLinkService {

    private final QmsCcDocumentLinkRepository linkRepository;
    private final DocumentRepository          documentRepository;
    private final OrgSecurityService          orgSecurity;

    @Transactional(readOnly = true)
    public List<QmsCcDocumentLink> linksForCc(Long ccId) {
        return linkRepository.findAllByChangeControlIdAndIsDeletedFalseOrderByLinkedAtDesc(ccId);
    }

    @Transactional(readOnly = true)
    public List<QmsCcDocumentLink> linksForDoc(Long docId) {
        return linkRepository.findAllByDocumentIdAndIsDeletedFalseOrderByLinkedAtDesc(docId);
    }

    @Transactional
    public QmsCcDocumentLink link(Long ccId, Long docId) {
        if (linkRepository.existsByChangeControlIdAndDocumentIdAndIsDeletedFalse(ccId, docId)) {
            throw AppException.conflict("That document is already linked to this change control.");
        }
        Document doc = documentRepository.findById(docId)
                .orElseThrow(() -> AppException.notFound("Document", docId));
        User u = orgSecurity.currentUser().orElse(null);
        QmsCcDocumentLink link = QmsCcDocumentLink.builder()
                .changeControlId(ccId)
                .documentId(docId)
                .documentNumber(doc.getDocNumber())
                .documentTitle(doc.getTitle())
                .linkedById(u == null ? null : u.getId())
                .linkedByName(u == null ? null : u.getUsername())
                .linkedAt(LocalDateTime.now())
                .build();
        return linkRepository.save(link);
    }

    @Transactional
    public void unlink(Long linkId) {
        QmsCcDocumentLink l = linkRepository.findById(linkId)
                .orElseThrow(() -> AppException.notFound("CC-Document link", linkId));
        l.setIsDeleted(true);
        linkRepository.save(l);
    }
}
