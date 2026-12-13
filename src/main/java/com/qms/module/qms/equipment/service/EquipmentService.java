package com.qms.module.qms.equipment.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.equipment.entity.Equipment;
import com.qms.module.qms.equipment.entity.EquipmentEvent;
import com.qms.module.qms.equipment.repository.EquipmentEventRepository;
import com.qms.module.qms.equipment.repository.EquipmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Phase 3 Block #7 — equipment master + calibration / PM / qualification events.
 *
 * recordEvent() stamps the right side-effects on the master:
 *   CALIBRATION / PASS         → nextCalibrationOn += interval
 *   PM / PASS                  → nextPmOn += interval
 *   IQ/OQ/PQ / PASS            → status IN_SERVICE (if currently PENDING_QUALIFICATION)
 *   anything / FAIL            → status UNDER_MAINTENANCE
 *   DECOMMISSION / PASS        → status RETIRED
 *
 * next_due_on on the event wins if the caller supplies it; otherwise we
 * compute it from the equipment's configured interval.
 */
@Service
@RequiredArgsConstructor
public class EquipmentService {

    private final EquipmentRepository       equipRepo;
    private final EquipmentEventRepository  eventRepo;
    private final OrgSecurityService        orgSecurity;

    @Transactional(readOnly = true)
    public List<Equipment> list() {
        return equipRepo.findAllByIsDeletedFalseOrderByEquipmentTagAsc();
    }

    @Transactional(readOnly = true)
    public Equipment get(Long id) {
        return equipRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Equipment", id));
    }

    @Transactional
    public Equipment save(Equipment req) {
        Equipment row = req.getId() == null ? new Equipment() : get(req.getId());
        if (row.getId() == null) {
            if (req.getEquipmentTag() == null || req.getName() == null) {
                throw AppException.badRequest("equipmentTag and name are required.");
            }
            if (equipRepo.findByEquipmentTagAndIsDeletedFalse(req.getEquipmentTag()).isPresent()) {
                throw AppException.badRequest("Equipment tag already exists: " + req.getEquipmentTag());
            }
            row.setEquipmentTag(req.getEquipmentTag());
        }
        row.setName(req.getName());
        row.setModel(req.getModel());
        row.setSerialNo(req.getSerialNo());
        row.setManufacturer(req.getManufacturer());
        row.setLocation(req.getLocation());
        row.setDepartmentId(req.getDepartmentId());
        row.setCriticality(req.getCriticality() == null ? Equipment.Criticality.MEDIUM : req.getCriticality());
        row.setStatus(req.getStatus() == null ? Equipment.Status.IN_SERVICE : req.getStatus());
        row.setInstalledOn(req.getInstalledOn());
        row.setNextCalibrationOn(req.getNextCalibrationOn());
        row.setNextPmOn(req.getNextPmOn());
        row.setCalibrationIntervalMonths(req.getCalibrationIntervalMonths());
        row.setPmIntervalMonths(req.getPmIntervalMonths());
        row.setNotes(req.getNotes());
        return equipRepo.save(row);
    }

    @Transactional
    public void delete(Long id) {
        Equipment e = get(id);
        e.setIsDeleted(true);
        equipRepo.save(e);
    }

    @Transactional(readOnly = true)
    public List<EquipmentEvent> events(Long equipmentId) {
        return eventRepo.findAllByEquipmentIdAndIsDeletedFalseOrderByPerformedAtDesc(equipmentId);
    }

    @Transactional
    public EquipmentEvent recordEvent(Long equipmentId, EquipmentEvent req) {
        Equipment eq = get(equipmentId);
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        LocalDateTime now = ZoneIds.nowApp();

        EquipmentEvent evt = EquipmentEvent.builder()
                .equipmentId(equipmentId)
                .kind(req.getKind())
                .performedAt(req.getPerformedAt() == null ? now : req.getPerformedAt())
                .performedById(me.getId())
                .performedByName(me.getFullName())
                .outcome(req.getOutcome())
                .narrative(req.getNarrative())
                .reportRef(req.getReportRef())
                .nextDueOn(req.getNextDueOn())
                .build();
        EquipmentEvent saved = eventRepo.save(evt);

        // Side-effects on the master
        if (req.getOutcome() == EquipmentEvent.Outcome.FAIL) {
            eq.setStatus(Equipment.Status.UNDER_MAINTENANCE);
        } else if (req.getOutcome() == EquipmentEvent.Outcome.PASS) {
            switch (req.getKind()) {
                case CALIBRATION -> {
                    int m = eq.getCalibrationIntervalMonths() == null ? 12 : eq.getCalibrationIntervalMonths();
                    eq.setNextCalibrationOn(req.getNextDueOn() != null
                            ? req.getNextDueOn()
                            : now.toLocalDate().plusMonths(m));
                }
                case PM -> {
                    int m = eq.getPmIntervalMonths() == null ? 6 : eq.getPmIntervalMonths();
                    eq.setNextPmOn(req.getNextDueOn() != null
                            ? req.getNextDueOn()
                            : now.toLocalDate().plusMonths(m));
                }
                case IQ, OQ, PQ -> {
                    if (eq.getStatus() == Equipment.Status.PENDING_QUALIFICATION) {
                        eq.setStatus(Equipment.Status.IN_SERVICE);
                    }
                }
                case DECOMMISSION -> eq.setStatus(Equipment.Status.RETIRED);
                case REPAIR -> {
                    if (eq.getStatus() == Equipment.Status.UNDER_MAINTENANCE) {
                        eq.setStatus(Equipment.Status.IN_SERVICE);
                    }
                }
            }
        }
        equipRepo.save(eq);
        return saved;
    }
}
