package com.qms.module.dms.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.admin.pdftemplate.entity.PdfTemplate;
import com.qms.module.dms.copy.DmsSettings;
import com.qms.module.dms.copy.DmsSettingsRepository;
import com.qms.module.dms.copy.DocumentCopy;
import com.qms.module.dms.design.PageDesign;
import com.qms.module.dms.design.Receipt;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.enums.DocumentCopyType;
import com.qms.module.dms.service.DmsCopyWatermarkService.Mark;
import com.qms.module.dms.service.storage.StorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.util.UriUtils;

import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/** Files that leave the system: read from storage, checked, and marked with what they are. */
@Component
@RequiredArgsConstructor
public class DocumentFiles {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter DAY  = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final StorageService          storage;
    private final FileValidator           validator;
    private final DmsCopyWatermarkService stamps;
    private final DmsSettingsRepository   settings;
    private final PageDesign              design;
    private final Receipt                 receipts;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    public static boolean isPdf(Document doc) {
        return doc.isPdf();
    }

    /** The stored file, exactly as it was uploaded: a file that changed in storage is not handed out. */
    public byte[] original(Document doc) { return read(doc.getStorageKey(), doc.getSha256Checksum()); }

    /** What the PDF was made from, as it was uploaded. */
    public byte[] source(Document doc) { return read(doc.getSourceStorageKey(), doc.getSourceChecksum()); }

    /** A protected or damaged PDF can't be stamped, so nobody could use it once it is effective. */
    public boolean cannotBeMarked(Document doc) { return !stamps.canStamp(original(doc)); }

    /** A stored file, checked against the checksum it had when it came. */
    public byte[] read(String key, String checksum) {
        byte[] bytes;
        try (InputStream in = storage.retrieve(key)) {
            bytes = in.readAllBytes();
        } catch (IOException e) {
            throw AppException.internalError("The file could not be read: " + e.getMessage());
        }
        validator.verifyChecksum(bytes, checksum);
        return bytes;
    }

    /** The file without a stamp. A document written here is not complete without its header, footer and approval page. */
    public byte[] unmarked(Document doc) {
        return Boolean.TRUE.equals(doc.getWritten()) ? design.apply(doc, original(doc), settings.current().look().style()).pdf() : original(doc);
    }

    /** What an ordinary download or a look on screen gives. */
    public byte[] marked(Document doc, String viewer) { return marked(doc, original(doc), viewer, link(doc)); }

    /** A version that is no longer used, for example for an auditor: every page says so. */
    public byte[] closed(Document doc, String viewer) {
        String now = TIME.format(ZoneIds.nowApp()), what = doc.getStatus().name();
        DmsSettings.Style style = settings.current().look().style();
        PageDesign.Designed d = design.apply(doc, original(doc), style);
        return stamps.stamp(d.pdf(), new Mark(what + " - DO NOT USE", new Color(176, 32, 32),
                List.of(title(doc), what + (doc.getClosedOn() == null ? "" : " since " + DAY.format(doc.getClosedOn())) + " · for reference only · " + now + " · " + viewer),
                link(doc), tokens(doc, viewer, now)), style.withoutPicture(), d.pages());
    }

    /** How a text that is not saved yet will look. */
    public byte[] preview(Document doc, byte[] pdf, String viewer) { return marked(doc, pdf, viewer, null); }

    private byte[] marked(Document doc, byte[] pdf, String viewer, String link) {
        String made = title(doc);
        String now = TIME.format(ZoneIds.nowApp());
        Map<String, String> tokens = tokens(doc, viewer, now);
        String by = " · " + now + " · " + viewer + " · ";
        DmsSettings.Style style = settings.current().look().style();
        PageDesign.Designed d = design.apply(doc, pdf, style);
        return stamps.stamp(d.pdf(), doc.isEffective()
                ? new Mark("UNCONTROLLED COPY", Color.GRAY,
                        List.of(made, "UNCONTROLLED COPY" + by + "Check the current version in the DMS before use"), link, tokens)
                // The picture may say "approved", so it is only for effective documents.
                : new Mark("NOT EFFECTIVE - DO NOT USE", new Color(176, 32, 32),
                        List.of(made, "NOT EFFECTIVE" + by + "Only for writing and approving this version"), link, tokens), doc.isEffective() ? style : style.withoutPicture(), d.pages());
    }

    /** Two pages of an ordinary download, one with header and footer and one without, to try the settings out. */
    public byte[] sample(DmsSettings.Style style, PdfTemplate frame) {
        String now = TIME.format(ZoneIds.nowApp()), number = "DOC-SOP-0001", title = "Cleaning of the mixing room";
        PageDesign.Designed d = design.sample(stamps.samplePages(), frame, style, title, number);
        return stamps.stamp(d.pdf(), new Mark("UNCONTROLLED COPY", Color.GRAY,
                List.of(number + " v1.0 · " + title, "UNCONTROLLED COPY · " + now + " · a.user · Check the current version in the DMS before use"),
                site() + "/dms", Map.of("record", number, "version", "1.0", "title", title, "user", "a.user", "time", now, "date", DAY.format(ZoneIds.nowApp()))),
                style, d.pages());
    }

    private static Map<String, String> tokens(Document doc, String user, String time) {
        return Map.of("record", doc.getDocNumber(), "version", doc.getVersion(), "title", doc.getTitle(), "user", user, "time", time, "date", DAY.format(ZoneIds.nowApp()));
    }

    private static String title(Document doc) {
        return doc.getDocNumber() + " v" + doc.getVersion() + " · "
                + (Boolean.TRUE.equals(doc.getTemporary()) ? "TEMPORARY, valid until " + doc.getExpiryDate() + " · " : "") + doc.getTitle();
    }

    /** One issued copy, with its number. */
    public byte[] copy(Document doc, DocumentCopy c) { return copies(doc, List.of(c)); }

    private byte[] copy(Document doc, PageDesign.Designed d, DocumentCopy c, DmsSettings.Style style) {
        String label = c.getType().label().toUpperCase(Locale.ROOT);
        String second = label + " " + c.getCopyNumber() + (c.getPrintCount() > 1 ? " · reprint " + (c.getPrintCount() - 1) : "") + (c.place().isBlank() ? "" : " · " + c.place())
                + " · issued " + DAY.format(c.getIssuedAt()) + " by " + c.getIssuedByName()
                + (c.getExpiresOn() == null ? "" : " · valid until " + DAY.format(c.getExpiresOn()));
        Color colour = c.getType() == DocumentCopyType.CONTROLLED || c.getType() == DocumentCopyType.MASTER || c.getType() == DocumentCopyType.CERTIFIED
                ? new Color(176, 32, 32) : new Color(64, 96, 160);
        String number = c.getCopyNumber().substring(c.getCopyNumber().lastIndexOf('/') + 1);
        byte[] pages = c.getType() == DocumentCopyType.CERTIFIED ? stamps.join(List.of(d.pdf(), certificate(doc, c))) : d.pdf();
        return stamps.stamp(pages, new Mark(label + " " + number, colour,
                List.of(title(doc), second),
                site() + "/dms/check?c=" + c.getCheckCode(), tokens(doc, c.getIssuedByName(), TIME.format(c.getIssuedAt()))), style, d.pages());
    }

    /** The last page of a certified true copy. */
    private byte[] certificate(Document doc, DocumentCopy c) {
        List<String[]> facts = List.of(new String[]{"Copy number", c.getCopyNumber()}, new String[]{"Copy of", doc.getDocNumber() + ", version " + doc.getVersion()},
                new String[]{"Effective since", doc.getEffectiveDate() == null ? "Not set" : DAY.format(doc.getEffectiveDate())},
                new String[]{"Fingerprint of the original (SHA-256)", String.valueOf(c.getSourceChecksum())});
        return receipts.draw("Certified true copy", doc.getTitle(), facts, c.getStatement(),
                List.of(new Receipt.Line("Compared and certified by", receipts.name(c.getIssuedByName()), TIME.format(c.getIssuedAt()))), design.signedNote());
    }

    public byte[] copies(Document doc, List<DocumentCopy> copies) {
        DmsSettings.Style style = settings.current().look().style();
        PageDesign.Designed d = design.apply(doc, original(doc), style);
        return stamps.join(copies.stream().map(c -> copy(doc, d, c, style)).toList());
    }

    /** Leads to the page that says whether this version is still current. */
    private String link(Document doc) {
        return site() + "/dms/check?d=" + UriUtils.encodeQueryParam(doc.getDocNumber(), StandardCharsets.UTF_8) + "&v=" + doc.getVersion();
    }

    /** The address people use the application at: where this request came from, or the configured one. */
    public String site() {
        // Only addresses the CORS settings allow get this far with an Origin.
        String origin = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes r
                ? r.getRequest().getHeader(HttpHeaders.ORIGIN) : null;
        return origin != null && origin.startsWith("http") ? origin : baseUrl;
    }

    public static ResponseEntity<byte[]> answer(byte[] bytes, String name, String mimeType, boolean onScreen, HttpHeaders extra) {
        ContentDisposition.Builder d = onScreen ? ContentDisposition.inline() : ContentDisposition.attachment();
        return ResponseEntity.ok().headers(extra)
                .header(HttpHeaders.CONTENT_DISPOSITION, d.filename(name, StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType(mimeType)).contentLength(bytes.length).body(bytes);
    }
}
