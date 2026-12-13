package com.qms.module.lms.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.lms.dto.request.ClassroomRequest;
import com.qms.module.lms.dto.response.ClassroomResponse;
import com.qms.module.lms.entity.Classroom;
import com.qms.module.lms.repository.ClassroomRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ClassroomService {

    private final ClassroomRepository repository;

    public List<ClassroomResponse> listAll(boolean activeOnly) {
        List<Classroom> rows = activeOnly
                ? repository.findByIsActiveTrueOrderByNameAsc()
                : repository.findAll();
        return rows.stream().map(this::toResponse).toList();
    }

    public ClassroomResponse getById(Long id) {
        return toResponse(findOrThrow(id));
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.TRAINING,
             entityType = "Classroom", description = "Classroom created")
    @Transactional
    public ClassroomResponse create(ClassroomRequest req) {
        if (repository.existsByCode(req.getCode())) {
            throw AppException.conflict("Classroom code already exists: " + req.getCode());
        }
        Classroom c = Classroom.builder()
                .code(req.getCode())
                .name(req.getName())
                .location(req.getLocation())
                .capacity(req.getCapacity())
                .equipment(req.getEquipment())
                .description(req.getDescription())
                .isActive(req.getIsActive() == null ? Boolean.TRUE : req.getIsActive())
                .createdBy(currentUsername())
                .build();
        c = repository.save(c);
        log.info("Classroom created id={} code={} capacity={}", c.getId(), c.getCode(), c.getCapacity());
        return toResponse(c);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.TRAINING,
             entityType = "Classroom", entityIdArgIndex = 0, description = "Classroom updated")
    @Transactional
    public ClassroomResponse update(Long id, ClassroomRequest req) {
        Classroom c = findOrThrow(id);

        if (req.getCode() != null && !req.getCode().equals(c.getCode())) {
            if (repository.existsByCode(req.getCode())) {
                throw AppException.conflict("Classroom code already exists: " + req.getCode());
            }
            c.setCode(req.getCode());
        }
        if (req.getName()        != null) c.setName(req.getName());
        if (req.getLocation()    != null) c.setLocation(req.getLocation());
        if (req.getCapacity()    != null) c.setCapacity(req.getCapacity());
        if (req.getEquipment()   != null) c.setEquipment(req.getEquipment());
        if (req.getDescription() != null) c.setDescription(req.getDescription());
        if (req.getIsActive()    != null) c.setIsActive(req.getIsActive());

        return toResponse(repository.save(c));
    }

    @Audited(action = AuditAction.DELETE, module = AuditModule.TRAINING,
             entityType = "Classroom", entityIdArgIndex = 0, description = "Classroom retired")
    @Transactional
    public void retire(Long id) {
        Classroom c = findOrThrow(id);
        c.setIsActive(false);
        repository.save(c);
    }

    private Classroom findOrThrow(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> AppException.notFound("Classroom", id));
    }

    private ClassroomResponse toResponse(Classroom c) {
        return ClassroomResponse.builder()
                .id(c.getId())
                .code(c.getCode())
                .name(c.getName())
                .location(c.getLocation())
                .capacity(c.getCapacity())
                .equipment(c.getEquipment())
                .description(c.getDescription())
                .isActive(c.getIsActive())
                .createdAt(c.getCreatedAt())
                .updatedAt(c.getUpdatedAt())
                .createdBy(c.getCreatedBy())
                .build();
    }

    private String currentUsername() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a != null && a.getName() != null ? a.getName() : "SYSTEM";
    }
}
