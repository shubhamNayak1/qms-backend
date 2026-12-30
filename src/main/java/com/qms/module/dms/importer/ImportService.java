package com.qms.module.dms.importer;

import com.qms.common.exception.AppException;
import com.qms.module.dms.access.*;
import com.qms.module.dms.dto.request.UploadRequest;
import com.qms.module.dms.dto.response.DocumentResponse;
import com.qms.module.dms.enums.AccessLevel;
import com.qms.module.dms.enums.RiskLevel;
import com.qms.module.dms.service.DocumentNumberService;
import com.qms.module.dms.service.DocumentService;
import com.qms.module.dms.type.DocumentTypeService;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Many documents at once: an Excel list with one row per document, and their files.
 * Every row is an upload of its own, so one bad row does not hold up the others.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImportService {

    static final int MOST = 200;
    private static final List<DateTimeFormatter> DATES = List.of(DateTimeFormatter.ISO_LOCAL_DATE, DateTimeFormatter.ofPattern("d/M/yyyy"),
            DateTimeFormatter.ofPattern("d-M-yyyy"), DateTimeFormatter.ofPattern("d.M.yyyy"), DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH));

    /** The columns of the list, with what to write in them. */
    enum Column {
        TITLE("Title", "Required."), TYPE("Type", "Required. One of the names below."), FILE("File name", "The file you add with this list, like SOP-12.pdf or SOP-12.docx."),
        PDF("PDF of the file", "When the file is Word, Excel, PowerPoint or a picture: its PDF, like SOP-12.pdf. You can also add it later, before the review."),
        PAPER("Paper location", "Instead of a file: where the paper original is kept."), DEPARTMENT("Department", "Required for restricted documents."),
        OWNER("Owner", "Username. Empty: you."), LEVEL("Access level", "Public, Restricted, Confidential or Top secret. Empty: Public."),
        CONTROLLED("Controlled", "Yes or No. Empty: Yes. Readers of a controlled document confirm that they read it."),
        NUMBER("Number", "Only to keep a number it already has. Empty: the next free number."), VERSION("Version", "Only to keep the version it already has. Empty: the first version."),
        REVIEW("Review date", "Like 2027-06-30."), EXPIRY("Expiry date", "Like 2027-06-30."), TAGS("Tags", "Separated by commas."), DESCRIPTION("Description", ""),
        SITE("Site", ""), PROCESS("Process", ""), RISK("Risk level", "Low, Medium or High."), RETENTION("Retention category", ""),
        PUBLISHER("Publisher", "For external documents."), EDITION("Edition", "For external documents."), LINK("Link", "For external documents. Starts with https://");

        final String label, help;
        Column(String label, String help) { this.label = label; this.help = help; }
    }

    /** @param problem why this row can't be taken over; null when it can, or was */
    public record Row(int line, String title, String fileName, String docNumber, String problem) {}
    public record Result(List<Row> rows, int good, int bad, List<String> unusedFiles) {}
    private record Entry(int line, String title, String fileName, String pdfName, UploadRequest request, String problem) {}

    private final DocumentService       documents;
    private final DocumentNumberService numbers;
    private final DocumentTypeService types;
    private final DmsAccess           permissions;
    private final DmsPeople           people;

    /** Looks for mistakes without storing anything. */
    public Result check(MultipartFile list, Set<String> fileNames) {
        permissions.require(DmsAction.UPLOAD);
        List<Entry> entries = read(list, fileNames);
        return result(entries.stream().map(e -> new Row(e.line(), e.title(), e.fileName(), null, e.problem())).toList(), fileNames, entries);
    }

    /** Takes over every row without a mistake, each as a draft. */
    public Result run(MultipartFile list, List<MultipartFile> files, boolean allowDuplicates) {
        permissions.require(DmsAction.UPLOAD);
        Map<String, MultipartFile> byName = new HashMap<>();
        for (MultipartFile f : files) byName.put(key(f.getOriginalFilename()), f);
        List<Row> rows = new ArrayList<>();
        List<Entry> entries = read(list, byName.keySet());
        for (Entry e : entries) {
            String number = null, problem = e.problem();
            if (problem == null) {
                e.request().setAllowDuplicate(allowDuplicates);
                try {
                    DocumentResponse d = documents.upload(e.fileName() == null ? null : byName.get(key(e.fileName())),
                            e.pdfName() == null ? null : byName.get(key(e.pdfName())), e.request());
                    number = d.getDocNumber() + " v" + d.getVersion();
                } catch (AppException ex) {
                    problem = ex.getMessage();
                } catch (RuntimeException ex) {
                    log.warn("Import row {} failed", e.line(), ex);
                    problem = "This row could not be stored. Try it again on its own.";
                }
            }
            rows.add(new Row(e.line(), e.title(), e.fileName(), number, problem));
        }
        return result(rows, byName.keySet(), entries);
    }

    /** An empty list with the right headings and a page that explains them. */
    public byte[] template() {
        permissions.require(DmsAction.UPLOAD);
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle bold = book.createCellStyle();
            Font font = book.createFont();
            font.setBold(true);
            bold.setFont(font);
            Sheet sheet = book.createSheet("Documents"), help = book.createSheet("Help");
            org.apache.poi.ss.usermodel.Row head = sheet.createRow(0);
            int line = 0;
            for (Column c : Column.values()) {
                Cell cell = head.createCell(c.ordinal());
                cell.setCellValue(c.label);
                cell.setCellStyle(bold);
                sheet.setColumnWidth(c.ordinal(), 20 * 256);
                put(help, line++, bold, c.label, c.help);
            }
            sheet.createFreezePane(0, 1);
            put(help, ++line, bold, "Types", "");
            for (DocumentTypeService.View t : types.all()) if (t.active()) put(help, ++line, null, t.name(), "");
            help.setColumnWidth(0, 40 * 256);
            help.setColumnWidth(1, 90 * 256);
            book.write(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw AppException.internalError("The list could not be made: " + ex.getMessage());
        }
    }

    private static void put(Sheet s, int line, CellStyle first, String a, String b) {
        org.apache.poi.ss.usermodel.Row r = s.createRow(line);
        r.createCell(0).setCellValue(a);
        if (first != null) r.getCell(0).setCellStyle(first);
        r.createCell(1).setCellValue(b);
    }

    // ── Reading the list ─────────────────────────────────────

    private List<Entry> read(MultipartFile list, Set<String> fileNames) {
        if (list == null || list.isEmpty()) throw AppException.badRequest("Choose the Excel list.");
        Set<String> files = fileNames.stream().map(ImportService::key).collect(Collectors.toSet());
        Map<String, User> owners = people.active().stream().collect(Collectors.toMap(u -> u.getUsername().toLowerCase(Locale.ROOT), Function.identity(), (a, b) -> a));
        Map<String, String> typeCodes = new HashMap<>();
        types.all().stream().filter(DocumentTypeService.View::active).forEach(t -> { typeCodes.put(t.code().toLowerCase(Locale.ROOT), t.code()); typeCodes.put(t.name().toLowerCase(Locale.ROOT), t.code()); });

        List<Entry> out = new ArrayList<>();
        try (Workbook book = WorkbookFactory.create(list.getInputStream())) {
            Sheet sheet = book.getSheetAt(0);
            DataFormatter format = new DataFormatter(Locale.ENGLISH);
            Map<Column, Integer> at = headings(sheet, format);
            Set<String> used = new HashSet<>(), numbers = new HashSet<>();
            for (int i = sheet.getFirstRowNum() + 1; i <= sheet.getLastRowNum(); i++) {
                org.apache.poi.ss.usermodel.Row row = sheet.getRow(i);
                Map<Column, String> v = new EnumMap<>(Column.class);
                if (row != null) at.forEach((c, n) -> { String s = value(row.getCell(n), format); if (!s.isEmpty()) v.put(c, s); });
                if (v.isEmpty()) continue;
                if (out.size() == MOST) throw AppException.badRequest("A list can have up to " + MOST + " documents. Split it into several lists.");
                String file = v.get(Column.FILE), pdf = v.get(Column.PDF);
                UploadRequest req = null;
                String problem = null;
                try {
                    req = request(v, owners, typeCodes);
                    for (String f : new String[]{file, pdf}) {
                        if (f != null && !files.contains(key(f))) throw AppException.badRequest("The file \"" + f + "\" was not added.");
                        if (f != null && !used.add(key(f))) throw AppException.badRequest("The file \"" + f + "\" is used twice.");
                    }
                    if (pdf != null && !key(pdf).endsWith(".pdf")) throw AppException.badRequest("\"" + pdf + "\" is no PDF.");
                    if (pdf != null && (file == null || key(file).endsWith(".pdf"))) throw AppException.badRequest("A PDF of the file is only for Word, Excel, PowerPoint and pictures.");
                    if (req.getKeepNumber() != null && !numbers.add(key(req.getKeepNumber()))) throw AppException.badRequest("The number " + req.getKeepNumber() + " is used by another row.");
                } catch (AppException ex) { problem = ex.getMessage(); }
                out.add(new Entry(i + 1, v.get(Column.TITLE), file, pdf, req, problem));
            }
        } catch (AppException ex) {
            throw ex;
        } catch (Exception ex) {
            throw AppException.badRequest("This list can't be read. Use the Excel list from this page.");
        }
        if (out.isEmpty()) throw AppException.badRequest("The list has no documents.");
        return out;
    }

    private static Map<Column, Integer> headings(Sheet sheet, DataFormatter format) {
        Map<Column, Integer> at = new EnumMap<>(Column.class);
        org.apache.poi.ss.usermodel.Row head = sheet.getRow(sheet.getFirstRowNum());
        if (head != null) for (Cell c : head) for (Column col : Column.values()) if (col.label.equalsIgnoreCase(format.formatCellValue(c).trim())) at.putIfAbsent(col, c.getColumnIndex());
        if (!at.containsKey(Column.TITLE) || !at.containsKey(Column.TYPE)) throw AppException.badRequest("The first row needs the headings \"Title\" and \"Type\". Use the Excel list from this page.");
        return at;
    }

    private static String value(Cell c, DataFormatter format) {
        if (c == null) return "";
        if (c.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(c)) return c.getLocalDateTimeCellValue().toLocalDate().toString();
        if (c.getCellType() == CellType.FORMULA) return format.formatCellValue(c, c.getSheet().getWorkbook().getCreationHelper().createFormulaEvaluator()).trim();
        return format.formatCellValue(c).trim();
    }

    private UploadRequest request(Map<Column, String> v, Map<String, User> owners, Map<String, String> typeCodes) {
        UploadRequest r = new UploadRequest();
        r.setTitle(max(v, Column.TITLE, 300));
        if (r.getTitle() == null) throw AppException.badRequest("The title is missing.");
        String type = v.getOrDefault(Column.TYPE, "");
        r.setCategory(typeCodes.get(type.toLowerCase(Locale.ROOT)));
        if (r.getCategory() == null) throw AppException.badRequest(type.isEmpty() ? "The type is missing." : "There is no document type \"" + type + "\".");
        String owner = v.get(Column.OWNER);
        if (owner != null) r.setOwnerId(Optional.ofNullable(owners.get(owner.toLowerCase(Locale.ROOT))).map(User::getId).orElseThrow(() -> AppException.badRequest("There is no active user \"" + owner + "\".")));
        r.setAccessLevel(v.containsKey(Column.LEVEL) ? choice(AccessLevel.class, v.get(Column.LEVEL), "access level") : AccessLevel.PUBLIC);
        r.setRiskLevel(v.containsKey(Column.RISK) ? choice(RiskLevel.class, v.get(Column.RISK), "risk level") : null);
        String controlled = v.getOrDefault(Column.CONTROLLED, "yes").toLowerCase(Locale.ROOT);
        if (!List.of("yes", "no").contains(controlled)) throw AppException.badRequest("Write Yes or No under Controlled.");
        r.setIsControlled(controlled.equals("yes"));
        r.setReviewDate(date(v, Column.REVIEW));
        r.setExpiryDate(date(v, Column.EXPIRY));
        r.setDepartment(max(v, Column.DEPARTMENT, 100));
        r.setTags(max(v, Column.TAGS, 500));
        r.setDescription(v.get(Column.DESCRIPTION));
        r.setSite(max(v, Column.SITE, 150));
        r.setProcess(max(v, Column.PROCESS, 150));
        r.setRetentionCategory(max(v, Column.RETENTION, 100));
        r.setPublisher(max(v, Column.PUBLISHER, 150));
        r.setEdition(max(v, Column.EDITION, 100));
        r.setSourceLink(max(v, Column.LINK, 500));
        if (r.getSourceLink() != null && !r.getSourceLink().matches("https?://\\S+")) throw AppException.badRequest("The link starts with http:// or https://.");
        r.setPaperLocation(max(v, Column.PAPER, 300));
        r.setKeepNumber(max(v, Column.NUMBER, 40));
        r.setKeepVersion(max(v, Column.VERSION, 10));
        if ((r.getKeepNumber() != null || r.getKeepVersion() != null) && !permissions.has(DmsAction.NUMBERING)) throw DmsAccess.missing(DmsAction.NUMBERING);
        if (r.getKeepNumber() != null) numbers.free(r.getKeepNumber());
        DocumentService.checkDetails(null, r.getReviewDate(), r.getExpiryDate(), r.getAccessLevel(), r.getDepartment());
        if (r.getKeepVersion() != null) types.of(r.getCategory()).scheme().parse(r.getKeepVersion());
        if (v.get(Column.FILE) != null && r.getPaperLocation() != null) throw AppException.badRequest("Give a file or a paper location, not both.");
        if (v.get(Column.FILE) == null && r.getPaperLocation() == null && r.getSourceLink() == null) throw AppException.badRequest("Give a file name or a paper location.");
        return r;
    }

    private static String max(Map<Column, String> v, Column c, int most) {
        String s = v.get(c);
        if (s != null && s.length() > most) throw AppException.badRequest(c.label + " can have up to " + most + " characters.");
        return s;
    }

    private static <E extends Enum<E>> E choice(Class<E> type, String text, String what) {
        try { return Enum.valueOf(type, text.trim().toUpperCase(Locale.ROOT).replace(' ', '_')); }
        catch (IllegalArgumentException ex) { throw AppException.badRequest("There is no " + what + " \"" + text + "\"."); }
    }

    private static LocalDate date(Map<Column, String> v, Column c) {
        String s = v.get(c);
        if (s == null) return null;
        for (DateTimeFormatter f : DATES) try { return LocalDate.parse(s, f); } catch (DateTimeParseException ignored) { /* the next way of writing it */ }
        throw AppException.badRequest(c.label + ": \"" + s + "\" is no date. Write it like 2027-06-30.");
    }

    private static Result result(List<Row> rows, Set<String> files, List<Entry> entries) {
        Set<String> named = entries.stream().flatMap(e -> java.util.stream.Stream.of(Optional.ofNullable(e.fileName()), Optional.ofNullable(e.pdfName()))).flatMap(Optional::stream).filter(Objects::nonNull).map(ImportService::key).collect(Collectors.toSet());
        int bad = (int) rows.stream().filter(r -> r.problem() != null).count();
        return new Result(rows, rows.size() - bad, bad, files.stream().filter(f -> !named.contains(key(f))).sorted().toList());
    }

    private static String key(String name) { return name == null ? "" : name.trim().toLowerCase(Locale.ROOT); }
}
