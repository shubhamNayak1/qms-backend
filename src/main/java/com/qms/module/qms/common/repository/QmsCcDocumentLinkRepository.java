package com.qms.module.qms.common.repository;

import com.qms.module.qms.common.entity.QmsCcDocumentLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface QmsCcDocumentLinkRepository extends JpaRepository<QmsCcDocumentLink, Long> {

    List<QmsCcDocumentLink> findAllByChangeControlIdAndIsDeletedFalseOrderByLinkedAtDesc(Long ccId);

    List<QmsCcDocumentLink> findAllByDocumentIdAndIsDeletedFalseOrderByLinkedAtDesc(Long docId);

    boolean existsByChangeControlIdAndDocumentIdAndIsDeletedFalse(Long ccId, Long docId);
}
