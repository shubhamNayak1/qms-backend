package com.qms.module.qms.common.repository;

import com.qms.module.qms.common.entity.QmsAttachmentVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface QmsAttachmentVersionRepository
        extends JpaRepository<QmsAttachmentVersion, Long> {

    /** Newest version first — drives the per-row history list. */
    List<QmsAttachmentVersion>
        findAllByAttachmentRowIdAndIsDeletedFalseOrderByVersionNoDesc(Long attachmentRowId);

    /** Max existing version for the row — used to allocate the next version_no. */
    long countByAttachmentRowIdAndIsDeletedFalse(Long attachmentRowId);
}
