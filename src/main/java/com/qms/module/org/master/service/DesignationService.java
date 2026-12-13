package com.qms.module.org.master.service;

import com.qms.common.exception.AppException;
import com.qms.module.org.master.entity.Designation;
import com.qms.module.org.master.repository.DesignationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class DesignationService {

    private final DesignationRepository repo;

    @Transactional(readOnly = true)
    public List<Designation> list() { return repo.findAllByIsDeletedFalseOrderByTitleAsc(); }

    @Transactional(readOnly = true)
    public List<Designation> activeByRank() {
        return repo.findAllByIsActiveTrueAndIsDeletedFalseOrderByRankLevelDesc();
    }

    @Transactional(readOnly = true)
    public Designation get(Long id) {
        return repo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Designation", id));
    }

    @Transactional
    public Designation save(Designation req) {
        if (req.getCode() == null || req.getTitle() == null) {
            throw AppException.badRequest("code and title are required.");
        }
        Designation row = req.getId() == null ? new Designation() : get(req.getId());
        if (row.getId() == null
                && repo.findByCodeAndIsDeletedFalse(req.getCode()).isPresent()) {
            throw AppException.badRequest("Designation code already exists: " + req.getCode());
        }
        row.setCode(req.getCode());
        row.setTitle(req.getTitle());
        row.setRankLevel(req.getRankLevel());
        row.setDescription(req.getDescription());

        // Phase 4 Stage 8E (TM-8) — stamp jd_updated_at when either
        // the JD body or the responsibilities list actually changes.
        boolean jdChanged =
                !Objects.equals(row.getJobDescription(),  req.getJobDescription())
             || !Objects.equals(row.getResponsibilities(), req.getResponsibilities());
        row.setJobDescription(req.getJobDescription());
        row.setResponsibilities(req.getResponsibilities());
        if (jdChanged) row.setJdUpdatedAt(LocalDateTime.now());

        row.setActive(req.isActive());
        return repo.save(row);
    }

    @Transactional
    public void softDelete(Long id) {
        Designation row = get(id);
        row.setDeleted(true);
        repo.save(row);
    }
}
