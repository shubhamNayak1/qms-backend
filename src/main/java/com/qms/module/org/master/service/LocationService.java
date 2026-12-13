package com.qms.module.org.master.service;

import com.qms.common.exception.AppException;
import com.qms.module.org.master.entity.Location;
import com.qms.module.org.master.repository.LocationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class LocationService {

    private final LocationRepository repo;

    @Transactional(readOnly = true)
    public List<Location> list() { return repo.findAllByIsDeletedFalseOrderByNameAsc(); }

    @Transactional(readOnly = true)
    public List<Location> listBySite(Long siteId) {
        return repo.findAllBySiteIdAndIsDeletedFalseOrderByNameAsc(siteId);
    }

    @Transactional(readOnly = true)
    public Location get(Long id) {
        return repo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Location", id));
    }

    @Transactional
    public Location save(Location req) {
        if (req.getCode() == null || req.getName() == null) {
            throw AppException.badRequest("code and name are required.");
        }
        Location row = req.getId() == null ? new Location() : get(req.getId());
        if (row.getId() == null
                && repo.findByCodeAndIsDeletedFalse(req.getCode()).isPresent()) {
            throw AppException.badRequest("Location code already exists: " + req.getCode());
        }
        row.setCode(req.getCode());
        row.setName(req.getName());
        row.setSiteId(req.getSiteId());
        row.setBuilding(req.getBuilding());
        row.setFloor(req.getFloor());
        row.setRoom(req.getRoom());
        row.setActive(req.isActive());
        return repo.save(row);
    }

    @Transactional
    public void softDelete(Long id) {
        Location row = get(id);
        row.setDeleted(true);
        repo.save(row);
    }
}
