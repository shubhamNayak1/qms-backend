package com.qms.module.dms.repository;

import com.qms.module.dms.entity.ArchivedDownloadLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ArchivedDownloadLogRepository extends JpaRepository<ArchivedDownloadLog, Long> {

    List<ArchivedDownloadLog> findByDocumentIdOrderByDownloadedAtDesc(Long documentId);
}
