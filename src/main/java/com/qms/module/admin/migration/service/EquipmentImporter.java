package com.qms.module.admin.migration.service;

import com.qms.module.admin.migration.entity.MigrationJob;
import com.qms.module.qms.equipment.entity.Equipment;
import com.qms.module.qms.equipment.service.EquipmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class EquipmentImporter implements TargetImporter {

    private final EquipmentService equipmentService;

    @Override public boolean handles(MigrationJob.TargetKind kind) {
        return kind == MigrationJob.TargetKind.EQUIPMENT;
    }

    @Override public ImportResult importOne(MigrationJob job, Map<String, String> src) {
        Equipment req = Equipment.builder()
                .equipmentTag(src.getOrDefault("equipment_tag", src.get("tag")))
                .name(src.get("name"))
                .model(src.get("model"))
                .serialNo(src.get("serial_no"))
                .manufacturer(src.get("manufacturer"))
                .location(src.get("location"))
                .installedOn(parseDate(src.get("installed_on")))
                .nextCalibrationOn(parseDate(src.get("next_calibration_on")))
                .nextPmOn(parseDate(src.get("next_pm_on")))
                .calibrationIntervalMonths(parseInt(src.get("calibration_interval_months")))
                .pmIntervalMonths(parseInt(src.get("pm_interval_months")))
                .notes(src.get("notes"))
                .build();
        Equipment saved = equipmentService.save(req);
        return new ImportResult(saved.getId(), saved.getEquipmentTag());
    }

    private static LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDate.parse(s.trim()); } catch (Exception e) { return null; }
    }
    private static Integer parseInt(String s) {
        if (s == null || s.isBlank()) return null;
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return null; }
    }
}
