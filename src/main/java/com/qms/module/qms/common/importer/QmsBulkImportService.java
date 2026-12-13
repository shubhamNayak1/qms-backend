package com.qms.module.qms.common.importer;

import com.qms.common.enums.Priority;
import com.qms.common.exception.AppException;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.user.repository.UserRepository;
import com.qms.module.qms.capa.dto.request.CapaRequest;
import com.qms.module.qms.capa.service.CapaService;
import com.qms.module.qms.changecontrol.dto.request.ChangeControlRequest;
import com.qms.module.qms.changecontrol.service.ChangeControlService;
import com.qms.module.qms.complaint.dto.request.MarketComplaintRequest;
import com.qms.module.qms.complaint.service.MarketComplaintService;
import com.qms.module.qms.common.dto.request.QmsBaseRequest;
import com.qms.module.qms.deviation.dto.request.DeviationRequest;
import com.qms.module.qms.deviation.service.DeviationService;
import com.qms.module.qms.incident.dto.request.IncidentRequest;
import com.qms.module.qms.incident.service.IncidentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.function.Function;

/**
 * Phase 4 Stage 9E — Bulk XLSX importer for every QMS record type.
 *
 * One service, five target services (CAPA / Deviation / Incident /
 * Change Control / Market Complaint). OOS is intentionally excluded
 * — its request shape (test result, specification, LIMS reference)
 * does not share QmsBaseRequest and warrants its own importer with
 * analyst + test fields; added separately when testers ask.
 *
 * Each row is parsed from the common columns below, mapped to the module-specific Request
 * DTO, and routed through that module's create() method so every
 * server-side side-effect (number allocation, workflow init, audit
 * log, Part-11 events) fires as if the user had typed the row.
 *
 * Columns (header row, case-insensitive, extra columns ignored):
 *   title           — required
 *   description     — optional
 *   priority        — LOW | MEDIUM | HIGH | CRITICAL (required)
 *   category        — optional
 *   department_code — optional; resolved via DepartmentRepository
 *   assignee        — optional username, resolved via UserRepository
 *   root_cause      — optional free text
 *
 * Per-row failures do NOT roll back previously-committed rows:
 * each row is a nested REQUIRES_NEW transaction so the caller sees
 * ok/failed/errors and can hand the user a clean error XLSX to fix.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QmsBulkImportService {

    private final CapaService            capaService;
    private final DeviationService       deviationService;
    private final IncidentService        incidentService;
    private final MarketComplaintService complaintService;
    private final ChangeControlService   changeControlService;
    private final DepartmentRepository   departmentRepository;
    private final UserRepository         userRepository;

    private static final List<String> COLUMNS = List.of(
            "title", "description", "priority", "category",
            "department_code", "assignee", "root_cause");

    public record ImportError(int rowNo, String message) {}
    public record ImportResult(int ok, int failed, List<ImportError> errors) {}

    /** Entry point. Per-row commit via nested REQUIRES_NEW. */
    public ImportResult importXlsx(String recordType, InputStream in) {
        Function<QmsBaseRequest, ?> dispatcher = resolveDispatcher(recordType);
        try (Workbook wb = new XSSFWorkbook(in)) {
            Sheet sheet = wb.getSheetAt(0);
            Map<String, Integer> headerIdx = readHeader(sheet);
            List<ImportError> errors = new ArrayList<>();
            int ok = 0, failed = 0;
            int lastRow = sheet.getLastRowNum();
            for (int r = 1; r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                if (row == null || isBlank(row, headerIdx)) continue;
                try {
                    runRow(recordType, dispatcher, row, headerIdx);
                    ok++;
                } catch (Exception e) {
                    failed++;
                    errors.add(new ImportError(r + 1, e.getMessage()));
                    log.warn("bulk-import row {} failed: {}", r + 1, e.getMessage());
                }
            }
            return new ImportResult(ok, failed, errors);
        } catch (IOException ex) {
            throw AppException.badRequest("Not a readable XLSX file: " + ex.getMessage());
        }
    }

    /** Download a starter template XLSX with the header row prefilled. */
    public byte[] templateXlsx(String recordType) {
        resolveDispatcher(recordType); // validates recordType
        try (SXSSFWorkbook wb = new SXSSFWorkbook(100);
             ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
            Sheet s = wb.createSheet(recordType);
            CellStyle hs = wb.createCellStyle();
            Font f = wb.createFont();
            f.setBold(true);
            hs.setFont(f);
            hs.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            hs.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            Row h = s.createRow(0);
            for (int i = 0; i < COLUMNS.size(); i++) {
                Cell c = h.createCell(i);
                c.setCellValue(COLUMNS.get(i));
                c.setCellStyle(hs);
            }
            // Example row to make the format obvious.
            Row ex = s.createRow(1);
            ex.createCell(0).setCellValue("Example " + recordType.toLowerCase() + " title");
            ex.createCell(1).setCellValue("Describe what happened, context and impact.");
            ex.createCell(2).setCellValue("HIGH");
            ex.createCell(3).setCellValue("Manufacturing");
            ex.createCell(4).setCellValue("QA");
            ex.createCell(5).setCellValue("");
            ex.createCell(6).setCellValue("");
            wb.write(buf);
            wb.dispose();
            return buf.toByteArray();
        } catch (IOException ex) {
            throw AppException.internalError("Template generation failed: " + ex.getMessage());
        }
    }

    // ─── Row handling ─────────────────────────────────────────

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void runRow(String recordType,
                       Function<QmsBaseRequest, ?> dispatcher,
                       Row row,
                       Map<String, Integer> headerIdx) {
        QmsBaseRequest req = buildRequest(recordType, row, headerIdx);
        dispatcher.apply(req);
    }

    private QmsBaseRequest buildRequest(String recordType, Row row, Map<String, Integer> idx) {
        String title     = cellStr(row, idx, "title");
        String descr     = cellStr(row, idx, "description");
        String priority  = cellStr(row, idx, "priority");
        String category  = cellStr(row, idx, "category");
        String deptCode  = cellStr(row, idx, "department_code");
        String assignee  = cellStr(row, idx, "assignee");
        String rootCause = cellStr(row, idx, "root_cause");

        if (title == null || title.isBlank())
            throw new IllegalArgumentException("title is required");
        if (priority == null || priority.isBlank())
            throw new IllegalArgumentException("priority is required");

        Priority pr;
        try { pr = Priority.valueOf(priority.trim().toUpperCase()); }
        catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "priority must be one of LOW|MEDIUM|HIGH|CRITICAL (got '" + priority + "')");
        }

        Long departmentId = null;
        if (deptCode != null && !deptCode.isBlank()) {
            var dept = departmentRepository.findByCodeAndIsDeletedFalse(deptCode.trim())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Unknown department_code '" + deptCode.trim() + "'"));
            departmentId = dept.getId();
        }
        Long assigneeId = null;
        if (assignee != null && !assignee.isBlank()) {
            var user = userRepository.findByUsernameAndIsDeletedFalse(assignee.trim())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Unknown assignee username '" + assignee.trim() + "'"));
            assigneeId = user.getId();
        }

        QmsBaseRequest req = newRequest(recordType);
        req.setTitle(title.trim());
        req.setDescription(descr);
        req.setPriority(pr);
        req.setCategory(category);
        req.setDepartmentId(departmentId);
        req.setAssignedToId(assigneeId);
        req.setRootCause(rootCause);
        return req;
    }

    // ─── Module wiring ────────────────────────────────────────

    private QmsBaseRequest newRequest(String recordType) {
        return switch (recordType) {
            case "CAPA"             -> new CapaRequest();
            case "DEVIATION"        -> new DeviationRequest();
            case "INCIDENT"         -> new IncidentRequest();
            case "MARKET_COMPLAINT" -> new MarketComplaintRequest();
            case "CHANGE_CONTROL"  -> new ChangeControlRequest();
            default -> throw AppException.badRequest("Unknown recordType: " + recordType);
        };
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private Function<QmsBaseRequest, ?> resolveDispatcher(String recordType) {
        return switch (recordType) {
            case "CAPA"             -> (Function) (req -> capaService.create((CapaRequest) req));
            case "DEVIATION"        -> (Function) (req -> deviationService.create((DeviationRequest) req));
            case "INCIDENT"         -> (Function) (req -> incidentService.create((IncidentRequest) req));
            case "MARKET_COMPLAINT" -> (Function) (req -> complaintService.create((MarketComplaintRequest) req));
            case "CHANGE_CONTROL"  -> (Function) (req -> changeControlService.create((ChangeControlRequest) req));
            default -> throw AppException.badRequest("Unknown recordType: " + recordType);
        };
    }

    // ─── Helpers ──────────────────────────────────────────────

    private Map<String, Integer> readHeader(Sheet sheet) {
        Row h = sheet.getRow(0);
        if (h == null) throw AppException.badRequest("Missing header row.");
        Map<String, Integer> idx = new HashMap<>();
        for (Cell c : h) {
            String v = cellValue(c);
            if (v == null) continue;
            idx.put(v.trim().toLowerCase().replace(' ', '_'), c.getColumnIndex());
        }
        if (!idx.containsKey("title") || !idx.containsKey("priority")) {
            throw AppException.badRequest(
                    "Header row must contain 'title' and 'priority'. Download the template.");
        }
        return idx;
    }

    private static boolean isBlank(Row row, Map<String, Integer> idx) {
        for (Integer i : idx.values()) {
            Cell c = row.getCell(i);
            if (c != null && !cellValue(c).isBlank()) return false;
        }
        return true;
    }

    private static String cellStr(Row row, Map<String, Integer> idx, String key) {
        Integer i = idx.get(key);
        if (i == null) return null;
        Cell c = row.getCell(i);
        if (c == null) return null;
        String v = cellValue(c);
        return v.isBlank() ? null : v;
    }

    private static String cellValue(Cell c) {
        if (c == null) return "";
        return switch (c.getCellType()) {
            case STRING -> c.getStringCellValue();
            case NUMERIC -> DateUtil.isCellDateFormatted(c)
                    ? c.getLocalDateTimeCellValue().toLocalDate().toString()
                    // Avoid trailing ".0" on whole numbers (e.g. row 3 → "3", not "3.0").
                    : stripDotZero(Double.toString(c.getNumericCellValue()));
            case BOOLEAN -> String.valueOf(c.getBooleanCellValue());
            case FORMULA -> {
                try { yield c.getStringCellValue(); }
                catch (IllegalStateException e) { yield Double.toString(c.getNumericCellValue()); }
            }
            default -> "";
        };
    }

    private static String stripDotZero(String s) {
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }
}
